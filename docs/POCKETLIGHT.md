# PocketLight contract, version 1

Status: approved by the author on 2026-12-08. Beta 53 builds the `engine` header field, `kb.engine()` and the `version` field of map and entity files (marked **Built in beta 53**). Everything else here describes what the app already does, or is a proposal until built. Decisions made by the author are marked **Decided**.

It describes what the engine does today (read from `PLUGINS.md` and the source at beta 52) and calls that **engine 1**. Lines marked **Proposal** are new ideas, not facts. Lines marked **Open** need a decision from the author.

## 1. What a contract means here

- A thing marked **stable** keeps working the same way in every later version of engine 1. It is never removed and never changes meaning.
- The app may add new things to engine 1. A plugin that does not use them is not affected.
- A change that would break a stable thing waits for engine 2.
- A thing marked **experimental** may change in any beta. Authors use it at their own risk.

## 2. The plugin header

Fields the app reads today (`Plugins.kt`):

| Field | Meaning |
|---|---|
| `id` | 2 to 64 characters: letters, digits, `. _ -`. Installing the same `id` again updates the plugin |
| `name` | Name shown in the list |
| `version`, `author`, `description` | Shown in the list |
| `permissions` | What the plugin may do (`screen`, `network`, `sensors` and others, see `PLUGINS.md`) |
| `scriptEngine` | `quickjs` (default) or `lua` |
| `callBudgetMs` | Time one script call gets: 300 (default) to 10000 |
| `display` | `fullscreen`, `landscape`, `landscape-right` or `floating` |
| `orientation` | `portrait`, `landscape` or `any` (game screens only) |

The header has no engine version today. `kb.supports(name)` checks single features one by one.

**Built in beta 53: the `engine` field.**

- `"engine": 1` is a whole number in the header.
- A missing field means 1, so every old plugin keeps running as it does today.
- **Decided:** an app that knows only engine 1 and meets `"engine": 2` refuses the plugin with a clear message telling the user to update the app ("this plugin needs a newer Expressive Keyboard Pro"). It does not run it.
- Old app versions read only the fields they know, so they should ignore a new `engine` field. This is read from the code and not tested on an old build.
- `kb.engine()` returns the number the app supports, so a script can check it.
- The field is checked before anything else in the header, so a plugin made for a newer engine gets the update message and not a complaint about its new fields.
- A value that is not a whole number of 1 or more (`0`, `1.5`, `"1"`, `true`) is refused with `engine: expected a whole number, 1 or more`.

## 3. Script languages

Decided by the author:

- Lua is the main language of PocketLight.
- QuickJS keeps everything it has now and keeps getting bug fixes. PocketLight features made for Lua do not come to QuickJS.
- No existing plugin is removed or broken.

**Proposal:** a QuickJS plugin that calls a Lua-only function gets a clear "Lua-only" message in the Script log, and `kb.supports(...)` returns `false` for it. Names that already work this way: `luaMath`, `luaSlice` (Lua only) and `packedLists` (QuickJS only).

**Decided:** 12.1.0 is the "current" QuickJS line. QuickJS keeps what it has in 12.1.0 and gets bug fixes. New PocketLight features are Lua only.

## 4. The scene (stable in engine 1, proposal)

A scene is a description of a 3D world drawn by the built-in engine. A plugin gives it to a `gl` layer as `scene: { ... }` in `kb.overlay`, and changes it later with `kb.scene(id, patch)`.

### World rules

- Right-handed, **+Y is up**.
- A camera with yaw 0 and pitch 0 looks toward **-Z**. Positive yaw turns it to the left.
- Angles are in degrees.
- An object's rotation `[x, y, z]` is applied as Y, then X, then Z (yaw, pitch, roll).
- Sizes are in the author's own units.

### Scene fields

| Field | Contents | Limits and defaults |
|---|---|---|
| `models` | `{ name: "cube" }` or `{ name: { src, rotate, center, fit, scale, anims } }` | No fixed number; the plugin's memory budget is the limit |
| `camera` | `pos`, `yaw`, `pitch`, `roll`, `fov`, `near`, `far`, `target` | `fov` 5 to 170 (default 60), `pitch` -89.9 to 89.9, `near` 0.05, `far` 200. `target` makes `yaw` and `pitch` ignored |
| `ambient` | A colour | Default `#333333` |
| `lights` | `{ type: "sun", dir, color, intensity }` or `{ type: "point", pos, color, intensity, range }` | Up to 8 lights. `range` 0 fades with distance squared |
| `fog` | `{ color, density, mode, start, end, height, heightBase, heightFalloff }` | `mode`: `exp2` (default), `exp` or `linear`. `null` means none |
| `objects` | `{ id, model, pos, rot, scale, visible, material, anim, pose }` | Up to 4096 (256 on a phone without OpenGL ES 3.0). No `id` means `o0`, `o1` and so on |

Model sources: a built-in shape (`cube`, `plane`, `sphere`, `cylinder`, `quad`), or a file of the plugin: `.obj` (with its `.mtl`) or `.glb` / `.gltf` (with its `.bin` and pictures).

### Material fields

`color`, `emissive`, `specular` (0 to 4), `shininess` (1 to 512), `texture`, `unlit`, `doubleSided`, `alphaCut` (0 to 1), `shader` (a `.frag` or `.glsl` file of the plugin, see Material shaders at the end of this file). Whatever a material does not name comes from the model. Lighting is per pixel (Blinn-Phong).

### Changing a scene: `kb.scene(id, patch)`

- Returns `true`, or `false` for an unknown layer.
- `camera` fields are merged one by one.
- `ambient`, `fog` and `lights` are replaced.
- `objects` is either a map `id -> fields` (an unknown id with a `model` adds an object, `null` removes one) or a list that replaces all objects.
- A new `kb.overlay` starts the scene again from its description.

### Moving many objects: `kb.sceneGroup` and `kb.sceneMove` (12.3.0 beta 63)

For hundreds of objects that move all the time, such as track links, wheels or a swarm.

- `kb.sceneGroup(id, name, ids)` remembers a list of object ids (text) of the layer under a name. Call it once. `nil` for `ids` forgets the group.
- `kb.sceneMove(id, name, pos, rot)` moves them. `pos` and `rot` are flat lists of numbers, three per object, in the order of `ids`. Either one may be `nil` to leave it as it is.
- Keep the two lists and write into them again each tick, so the script makes no new tables.
- An id that names no object is passed over. Returns `false` for an unknown layer or group.
- Only `pos` and `rot` are moved. Everything else stays with `kb.scene`.
- At most 20,000 ids in a group and 256 groups in a plugin. Check with `kb.supports("sceneMove")`.

```lua
kb.sceneGroup("world", "links", { "link1", "link2" })
local pos = { 0, 0, 0,  1, 0, 0 }
pos[1] = pos[1] + 0.1          -- x of link1
kb.sceneMove("world", "links", pos)
```

### Rigs: `kb.sceneRig` (12.3.0 beta 65)

An object with a `parent` keeps its place relative to that object (since 12.3.0 beta 39). `kb.sceneRig` attaches many parts in one call, where they stand now:

- `kb.sceneRig(id, root, parts)`: `id` is the gl element, `root` the object id of the body, `parts` a list of object ids. Returns how many changed, or `false` when the scene or the root does not exist.
- Then move or turn only the root (`kb.scene` or `kb.sceneMove`). Hiding the root hides its parts.
- A part's `pos` and `rot` are now **relative to its parent**. To spin a wheel or turn a turret, set that part's `rot`. A part can be the parent of others (gun on turret on hull).
- `kb.sceneRig(id, nil, parts)` lets the parts go where they stand.
- Keep the root's scale equal on all three axes if parts are turned. Check with `kb.supports("sceneRig")`.

```lua
kb.sceneRig("world", "car", { "wheelFL", "wheelFR", "wheelBL", "wheelBR" })
kb.scene("world", { objects = { car = { pos = { x, y, z }, rot = { 0, yaw, 0 } } } })
```

### Task lanes and new worlds (12.3.0 beta 65)

- `kb.task(file, input, done, ms, lane)`: `lane` is `"high"`, `"normal"` (the default) or `"low"`. It may also be the 4th value when you give no `ms`. With two or more threads, low tasks never take all of them.
- `kb.taskNewWorld()`: call it when a new match or level starts. Every task asked for before it is dropped: waiting ones never run, running ones never report. Returns how many. A stopped or restarted plugin drops its tasks by itself.
- While memory is short (under 450 MB free on the phone, or this process over 750 MB) one task runs at a time and spare task states are closed.
- Digs that follow each other within 60 ms are merged before the physics ground is rebuilt. A ray or other physics call still sees the newest ground.

### Background tasks: `kb.task` (12.3.0 beta 64)

Runs heavy work (building terrain, finding paths, sorting big lists) on other CPU cores, so the game does not stop while it runs.

- `kb.task(file, input, done, ms)` runs the Lua file `file` of the plugin with `input`. Later `done(result, err)` is called in the plugin: `err` is `nil` when it worked. Returns the id of the task.
- The task file calls `kb.onTask(function(input) ... return result end)`.
- A one-file plugin may give the code itself instead of a file name (text that contains `onTask`).
- `ms` is the time limit, 10000 by default and 60000 at most.
- A task has its own Lua state. It sees none of the plugin's variables, and only numbers, text, booleans and tables of them go in and out. Keep them small where you can: they are copied.
- Inside a task there are only the Lua basics and `kb.json`, `kb.vec3`, `kb.quat`, `kb.mat4`, `kb.clock` and `kb.noise`. No drawing, scene, storage or `print`.
- Up to three tasks run at once (fewer on a phone with few cores); the others wait in order. At most 32 may be waiting in a plugin. A task state may use 48 MB.
- `kb.taskCancel(id)` drops the result; a task that has already started still runs to its end.
- While the keyboard is hidden, results wait until it shows again.
- Do not count on variables of a task file being kept from one task to the next. Check with `kb.supports("task")`.

```lua
-- tasks/terrain.lua
kb.onTask(function(input)
    local heights = {}
    for i = 1, input.size * input.size do heights[i] = (i % 7) * 0.1 end
    return heights
end)
```

```lua
-- main.lua
kb.task("tasks/terrain.lua", { size = 128 }, function(heights, err)
    if err then kb.toast(err) return end
    -- use heights
end)
```

### Animation

`anim` and `pose` work on `.glb` / `.gltf` models with a skin. Up to 64 bones per skin, 4 bones per vertex, 64 clips per file. Not in engine 1: morph targets, normal maps, bloom and other post effects.

## 5. Map and entity files (stable in engine 1, proposal)

A plugin with files can keep worlds in separate JSON files. This exists today (11.2.45, `WorldFiles.kt`).

```
plugin.json   main.lua (or main.js)
maps/valley.json         where things stand, plus an optional camera, lights, fog and ground
entities/villager.json   a thing that is placed many times: model, size, clip, any numbers the game wants
models/villager.glb      the models (.glb, .gltf, .obj)
```

- A map has `"format": "kb-map"`. An entity has `"format": "kb-entity"`.
- A map object names an `entity` or a `model`, with `pos`, `rot`, `scale`, `anim`. Every other key is handed to the script untouched in `data`. The object's value wins over the entity's.
- Limits: 4,000,000 characters per file, up to 100,000 objects per map, `id` unique inside a map.
- Reading: `kb.loadMap(path)` and `kb.loadEntity(name)`. A problem (missing entity, bad object) goes into `problems` and the log, and the rest of the map still loads.
- Check with `kb.supports("worldFiles")`.

**Gap found:** neither file type has a version number.

**Decided, built in beta 53:** add `"version": 1` to both `kb-map` and `kb-entity`. A missing one means 1, so every existing file keeps working. The `version` of an entity is no longer handed to the script in `data`.

**Built in beta 53:** a file with a higher `version` than the app knows follows the same rule as the header: nothing is read from it, and the `problems` list says which file needs a newer app (a map gives no objects; an entity is `nil` and its objects are left out). A `version` that is not a whole number is a problem in the list, but the file is still read as version 1, so a file that already used the word for something else keeps working. Only a whole number above 1 is refused.

`kb-map` stays what it is: where things stand on a map. The Phase 4 editor does not save into it (see the next section).

## 5a. The scene file (new, Phase 4 editor saves here)

**Decided:** the Phase 4 editor saves into a separate scene file, not into `kb-map`.

**Built in beta 63** (the shape below is what the Studio writes):

```
scenes/house.json
{
  "format": "kb-scene", "version": 1, "name": "House",
  "models": { ... }, "camera": { ... }, "ambient": "#222233",
  "lights": [ ... ], "fog": { ... },
  "objects": [ ... ]
}
```

- The fields are exactly the scene fields in section 4, so one description works in code and in a file. A plugin loads it with `kb.loadScene(path)` and passes the result to `kb.overlay` as `scene`. `format`, `version` and `name` are not handed to the script. A problem goes to the log; a file that is not a scene (or has a newer `version`) throws a message the log shows.
- Same file rules as the world files: text, up to 4,000,000 characters, path letters, digits and `_ . / -`.
- Check with `kb.supports("sceneFiles")`.
- In the docked Studio, **Save scene** (toolbar) writes the scene as it stands now into `scenes/<name>.json` of a plugin with files; a second press writes the same file. Tap a scene file in the Project panel (or the eye in the Files tab) to show it with the real renderer without running the plugin. Drag a model into an open scene file and it is added to the file. Changes in a scene file are kept with **Save scene**, and the plugin keeps the file with **Update plugin**.
- An object may name an `entity` as in a map, so entities are shared between maps and scenes.

**Decided, built in beta 66:** a scene file may have an optional `"map": "maps/valley.json"` link. The scene places the camera, lights and fog, and the map places the many small things. A scene without the link works alone.

- `kb.loadScene` and the Studio follow the link: the map's objects are added after the file's own, a ground plane is made when the map has a `size` or a `ground` colour (id `ground`), and the map's models get names of their own in `models`. An object of the file that has the same id as one of the map keeps the file's. The map's camera, lights and fog are not used.
- An object with `"entity": "villager"` and no `"model"` takes its model from the entity file. Its size is the entity's `scale` times the object's own `scale`, and an `anim` the entity names is used when the object has none. An object that has both `entity` and `model` uses its own model. An entity object without an `id` is called `e<n>`.
- A missing map or entity file is a problem in the log; the rest of the file still loads.
- **Save scene** in the Studio writes the `map` link and the `entity` names back, not the map's objects, and writes an entity object's size relative to the entity's. So an object that comes from the map is edited in the map file, not in the scene file.
- Check with `kb.supports("sceneMapLink")`.

**Built in 12.2.0 beta 6:** a scene file may hold **material slots**, named materials that objects share:

```
"materials": { "brick": { "texture": "textures/brick.png", "color": [0.8, 0.4, 0.2], "shininess": 16 } },
"objects": [ { "id": "wall1", "model": "box", "material": "brick" }, { "id": "wall2", "model": "box", "material": "brick" } ]
```

- A slot holds the same fields as an object's `material` (`color`, `emissive`, `specular`, `shininess`, `texture`, `unlit`, `doubleSided`, `alphaCut`, `reflect`, `mirror`, `shader`). An object's `material` is either a slot name (a string) or its own values (an object), as before.
- `kb.loadScene` and the Studio give an object that names a slot the slot's values, so a game sees an ordinary `material` on the object. The `materials` field itself is not handed to the script. A slot name that `materials` does not list is a problem in the log and the Studio file list; that object then has no material of its own.
- Slot names are letters, digits, `_` and `-`, up to 40; a file holds up to 32 slots.
- **Save scene** writes the slot name and the `materials` table back. An object whose material was changed by hand (a colour, a picture) is written with its own values and is no longer linked to the slot.
- Only a scene file has slots. The `scene` of code written in a script has no `materials` field. There is no `kb.supports` flag for slots yet.

## 5c. Terrain files (new, 12.1.0 beta 66)

```
terrain/hills.json
{ "format": "kb-terrain", "version": 1, "name": "Hills", "size": [64, 64], "res": [65, 65],
  "color": [0.30, 0.55, 0.25], "uv": "tile", "heights": [ ...65 x 65 numbers, row by row (z), left to right (x)... ] }
```

- A terrain is a model file: `models: { ground: "terrain/hills.json" }`, then `{ id: "land", model: "ground" }`. It is centred on the origin in x and z; the heights are in y, in metres. One colour (the object's `material.color` changes it). Normals are smooth; the picture repeats every 8 metres, so a `material.texture` tiles.
- `size` is metres (above 0, at most 100,000); `res` is the points on each side (2 to 400); `heights` must hold `res[0] * res[1]` numbers (each limited to ±10,000). A file that does not read is a problem in the log and the Studio file list.
- The Studio's **Terrain** panel makes one (Hills, Flat, Island, Valley; size, detail, highest point) into the open scene file and paints the selected one with Raise, Lower, Smooth and Flatten brushes. A terrain lives in a scene file, so open or save one first. The brush changes the heights in memory and shows at once; Save scene keeps the link and the heights are written to the file; Update plugin installs them. The brush needs a terrain with rotation 0, 0, 0.
- Check with `kb.supports("terrainFiles")`.

### Height maps, pictures and the MCP tools (12.2.0 beta 31)

- **uv.** `"uv": "stretch"` in a terrain file puts one picture over the whole terrain (the left of the picture on the -x edge, the top on the -z edge). Without it (`"tile"`, the default) the picture repeats every 8 metres. Put the picture on the terrain object with `material.texture`.
- **Height map.** A grey picture becomes a terrain: black is the lowest ground, white the highest, and the top of the picture is the -z edge. In the Studio's **Terrain** panel, **Import height map** picks a picture from the phone and adds the terrain to the open scene file, with the size, detail and highest point chips deciding the result (a picture over 1024 pixels on a side is read smaller). **One picture over all** sets `"uv": "stretch"` for the next terrain.
- **MCP.** `make_terrain` (hills, flat, island, valley), `import_heightmap` (a picture of the project: size, size_z, res, height, low, invert, smooth, uv), `edit_terrain` (strokes: raise, lower, smooth, flatten) and `terrain_info` (size, heights, the steepest slope, a picture of the land in digits, and height, slope and normal at points). `import_texture` puts .png, .jpg and .webp pictures into a project as base64, so a height map or a ground picture can arrive that way. `make_terrain`, `import_heightmap` and `edit_terrain` need the scenes permission, `import_texture` the assets permission. See docs/MCP.md.

### Terrain collision (12.1.0 beta 68)

Collision is not automatic. Give the physics world the same ground the scene draws, with the object's `pos` and `scale` (a rotated terrain is not supported):

```lua
local place = { pos = { 0, 0, 0 }, scale = { 1, 1, 1 } }
local world = kb.physics.create({})
kb.physics.addMesh(world, kb.terrainMesh("terrain/hills.json", place))
local y = kb.terrainHeight("terrain/hills.json", 3, -2, place)   -- nil outside the terrain
```

A character or body added above the ground then lands on it. A game without `kb.physics` can set its height from `kb.terrainHeight`. Check `kb.supports("terrainCollision")`.

### Slope and normal (12.2.0 beta 31)

```lua
local n = kb.terrainNormal("terrain/hills.json", x, z, place)   -- { x =, y =, z = }, a unit vector, y is up; nil outside the terrain
local deg = kb.terrainSlope("terrain/hills.json", x, z, place)   -- 0 is flat, 90 is a wall; nil outside the terrain
```

Both read the same file and `place` as `kb.terrainHeight`. The normal is blended smoothly between the grid points (the drawn normals are made the same way), so a vehicle that tilts by it does not jump at the edge of a square. Leave `place` out for a terrain at the origin with size 1. Check `kb.supports("terrainNormal")`.

## 5g. Digging and filling (new, 12.3.0 beta 42)

A running game can change a terrain. The terrain file stays as it is; the holes are saved beside the app and are still there after a restart.

```lua
local place = { pos = {0, 0, 0}, scale = 1 }                 -- where the terrain object stands, not turned
local world = kb.physics.create({})
kb.physics.addTerrain(world, "terrain/hills.json", place)    -- collision that follows the digging
kb.terrainDig("terrain/hills.json", 3, -2, 1.5, 0.5, place)  -- x, z, radius, depth in metres
kb.terrainFill("terrain/hills.json", 3, -2, 1.5, 0.5, place)
kb.terrainReset("terrain/hills.json")                        -- takes all holes away
```

- `kb.terrainDig` and `kb.terrainFill` return true when the ground moved. A radius smaller than one grid square counts as one square. Radius and depth are at most 100.
- `kb.terrainHeight`, `terrainNormal`, `terrainSlope` and `terrainMesh` read the dug ground.
- Use `kb.physics.addTerrain(world, path, place, { friction, restitution })` for collision. A mesh you add yourself with `addMesh` does not change. A dig wakes sleeping bodies next to it, so they drop in.
- A terrain is drawn and collided in chunks of 40 x 40 squares, and only the changed chunks are rebuilt. A dug terrain has no lower-detail copies.
- `res` may now be up to 400 (25 cm detail over 100 m). That is 160,000 points, which costs memory, load time and frame time: test it on the phone.
- The holes are thrown away when the heights of the terrain file change.
- By hand: the Terrain panel has Dig and Fill brushes (they change the file) and **Reset dug holes** (removes what was dug while playing).
- Tunnels and caves are not possible. Check `kb.supports("terrainDig")`.

## 5f. Quality tiers (new, 12.1.0 beta 69)

The keyboard keeps one **quality tier** for every 3D layer: Low, Medium or High. A game cannot set it (the phone's owner can, in Diagnostics → Graphics quality), but it can read it and build lighter content on a lower tier.

| Tier | Lights per pixel | Highest resolution | Highest frame rate | Draw distance (scenes that set none) | Sun shadow |
|---|---|---|---|---|---|
| Low | 2 | x0.70 | 30 fps | 100 m | cheap |
| Medium | 4 | x1.00 | 60 fps | none | cheap |
| High | 8 | x1.00 | 60 fps | none | full |

- `kb.quality()` returns `"low"`, `"medium"` or `"high"`. In Auto the tier can change while the game runs, so ask again when it matters (for example when a scene is built). Check `kb.supports("qualityTiers")`.
- A scene's own `drawDistance` is cut to the tier's when the tier has one. Lights beyond the tier's count are not shaded (the first lights of the list count first, so put the sun first).
- Auto: the first start uses the phone's memory (2 GB or less: Low; up to about 3.5 GB: Medium; more: High). One step down when the resolution is already at its lowest step (or locked) and frames stay over 90% of the frame budget for about 300 frames. One step up after a long calm run (under 55% of the budget at full resolution, 1800 frames at least; a step up that is followed by a step down doubles the wait, up to 14,400). The tier it settled on is kept for the next start.
- The cheap sun shadow is part of the shader, so a change of it applies when the 3D program is built (the next time a game screen opens). Lights, resolution, frame rate and draw distance change at once.

## 5e. Sky and fog (new, 12.1.0 beta 67)

- A scene field `skybox` draws a sky behind everything: `"skybox": true`, `"skybox": "sunset"` (presets `day`, `sunset`, `night`, `overcast`), or `"skybox": { "preset": "day", "top": "#336", "horizon": "#cde", "bottom": "#554", "sun": true }`. It is a gradient from `bottom` (below the horizon) through `horizon` to `top`; with `sun` (default true) the glow of the first `directional` light is drawn where the sun is. `false` turns it off. It can be changed with `kb.scene` patches. It is a gradient and not a picture: a six-picture cubemap is not built yet.
- Fog stays what it was (`fog: { color, density }`, `null` for none). For fog that melts into the sky use the preset's horizon colour as the fog colour.
- **12.3.0 beta 48, fog types:** `mode: "linear"` fades from `start` to `end` (world units; `density: 0` switches distance fog off). `exp` and `exp2` use `density`.
- **Height fog:** `height` (0 = off) is how thick the fog is at `heightBase`; `heightFalloff` is how fast it thins out upwards. It works with or without distance fog. The sky itself is not fogged.
- **Tonemapping:** scene options `tonemap: "off" | "reinhard" | "aces"` and `exposure` (0.25 to 4, default 1). Done in the object shader with no extra pass. The sky, particles and `unlit` objects are not changed.
- All of it is in the Studio's World panel: **Fog type**, **Height fog**, **Tonemapping**, **Exposure**.
- **12.3.0 beta 49, style:** `lighting: "blinn" | "lambert" | "halfLambert"` (a shader file with `shadeLight` keeps its own lighting), `rim` (0 to 1, in the `gi` sky colour), `shadowFilter: "auto" | "hard" | "dither4" | "soft9"`, `fogSun` (0 to 1) and `fogSky` (true or false).
- **Day and night:** `timeOfDay` (0 to 24, below 0 = off). It tints the scene's own sun and ambient light, moves the first sun light and sets the sky and fog colours. A game makes a cycle by changing it over time. Turn `skybox` on to see the sky.
- The Studio's **Sky and fog** panel (docked editor) switches fog and sky on and off, sets how thick the fog is and picks a sky preset (the fog takes the horizon colour). The Baseplate and Flat terrain templates start with a day sky.

## 5d. The object library and the Cost panel (new, 12.1.0 beta 66)

- The **Object library** in the Inspector holds ready-made things (Tree, Bush, Rock, House, Wall, Fence, Lamp post, Crate, Barrel, Car, Tower, Bridge, Platform, Ramp, Table), each a few cubes, cylinders and spheres with colours, so nothing is loaded. Tapping one puts it where the camera looks (on the terrain if there is one) as objects named `<item><n>_<part>`. In an open scene file it is written into the file text; in a running scene it is live only, and Save scene keeps it.
- The **Cost** panel (docked editor only) shows the time the renderer spends sending each object: a running average per frame, the share of all measured objects, triangles and draw calls. Objects drawn together as instances share the call's time equally. **Exact (slower)** waits for the graphics chip after every object (glFinish), so the time includes its work, but the scene runs slowly and every wait has a fixed cost of its own on a tile-based chip: compare objects, do not add them up. The panel switches itself off when the Studio closes.

## 5b. Templates (new, 12.1.0 beta 64)

A template is a project: a plugin with its files. A project made from one is a normal plugin, so nothing about running it is special.

- The built-in map templates (Baseplate, Flat terrain, Village, Castle, Suburban, Racing, Pirate island, Western, City, Obby, Starting place, Capture the flag, Arena, Combat, Room, Empty map) are a `scenes/main.json` of basic shapes (cube, plane, sphere, cylinder; at most 240 objects) and a short script that loads it with `kb.loadScene`. The Starter game is a main script, a map file and an entity file (section 5).
- Your own template is a plugin with a `template.json` file: `{ "format": "kb-template", "version": 1, "name": "...", "description": "...", "engine": 1 }`. The Studio's **Make template** writes it.
- The importer (a plugin `.zip` or `.json`, kept as a template) refuses an engine number newer than the app's, a scene file that does not read, and a template over 6 MB of text. It warns about a script and about permissions. It never runs the script.

## 6. Capability checks

`kb.supports(name)` is the way to ask "does this phone and this app have it". Names that belong to the scene and games today: `scene3d`, `scene3dSkin`, `sceneDrawDistance`, `glInstancing`, `glTextures`, `glCull`, `glBigMesh`, `glTiles`, `worldFiles`, `sceneFiles`, `sceneMapLink`, `terrainFiles`, `terrainCollision`, `terrainNormal`, `qualityTiers`, `physics`, `screenOrientation`.

**Proposal:** keep `kb.supports` for single features and `engine` for the contract as a whole. A name never changes meaning once it is stable.

## 7. Stable, experimental and outside the contract

**Proposal for stable (engine 1):**

- Header fields in section 2.
- Everything the app shipped at beta 53 and the old-format map and entity files: they are kept in `app/src/test/resources/compat` and a test loads them on every push (beta 54).
- Scene fields, world rules and `kb.scene` rules in section 4 (not the options below).
- Map and entity files in section 5, and the scene file in section 5a once it is built.
- `kb.supports`, `kb.loadMap`, `kb.loadEntity`, `kb.loadScene`.

**Proposal for experimental:**

- Scene options `shadows`, `gi`, `culling`, `drawDistance`, `lod`, `ao`, `autoQuality`, `motionBlur` (0 to 0.8), and the material fields `reflect` and `mirror`.
- Sharing depth with a shader (the `uViewProj` family of uniforms).
- `kb.physics` (Jolt). **Decided:** experimental for now.
- Tile sets for big meshes (`glTiles`).

**Outside the contract (the app's own business):**

- The `.plpack` model packs and ETC1 copies. They live inside the app, authors never see them, and a plugin works the same with or without a pack.
- The report text, Diagnostics test switches and benchmark lines.
- Plugin Studio screens.

## 8. Decisions for the author

- [x] `engine` field: whole number, missing means 1 (section 2)
- [x] An app that meets a higher `engine`: refuse with a message telling the user to update the app (decided)
- [x] Add `"version": 1` to `kb-map` and `kb-entity` (decided)
- [x] A file with a higher `version`: refuse it and say which file needs a newer app (built in beta 53)
- [x] The editor saves into a separate scene file, not `kb-map` (decided)
- [x] A scene file may link to a map with an optional `"map"` field (decided). The rest of the shape in section 5a is a proposal until built
- [x] 12.1.0 is the QuickJS "current" line (decided)
- [x] The stable and experimental lists in section 7, with `kb.physics` experimental for now (decided)
- [x] This file lives at `docs/POCKETLIGHT.md` in the fork (decided)
- [x] `PLUGINS.md` points to `docs/POCKETLIGHT.md` (built in beta 53, in the `engine` row of Common fields)

## In-game UI kit (`kb.ui`, Lua only, beta 74)

```lua
local ui = kb.ui.new("hud")
ui:slider("steer", { x = 12, y = -12 })
ui:pedal("gas",    { x = -12, y = -12, label = "GAS" })
ui:pedal("brake",  { x = -76, y = -12, label = "BRAKE" })
ui:gauge("speed",  { x = -12, y = 12, r = 34, max = 200, label = "km/h" })

-- put ui:layer() after the gl layer, once:  kb.overlay({ glLayer, ui:layer() })
ui:start()
-- later: ui:value("steer") is -1..1, ui:down("gas"), ui:set("speed", 80), ui:stop()
```

Also `ui:button(id, { x, y, r, label, press = function() end })` and `ui:stick(id, { x, y, r })` (returns x, y). A negative `x` or `y` counts from the right or bottom edge. `ui:start()` captures all touches over the keyboard until `ui:stop()`.

## Positional audio (`kb.audioListener`, Lua and JS, beta 75)

```lua
-- each frame, with the camera
kb.audioListener({ x = cam.x, y = cam.y, z = cam.z, yaw = cam.yaw })

local id = kb.playAudio("engine.ogg", {
  loop = true, gapless = true,
  pos = { x = 0, y = 0, z = -20 },   -- a place in the scene
  doppler = 1,                       -- 0 off, 1 real physics, up to 4
  refDistance = 2, rolloff = 1,      -- full volume up to 2 units, then it fades
  maxDistance = 80,                  -- silent beyond this (default 20)
})

-- each frame, move the source
kb.setAudio(id, { pos = { x = car.x, y = car.y, z = car.z } })
```

The listener and the sources live in the same world as the 3D scene: +Y is up, yaw 0 faces -Z, a positive yaw turns left, and one unit is one metre for the doppler effect. The engine works out pan, volume and pitch for every positional sound. Height does not move a sound sideways, a sound closer than one unit to the listener is pulled to the centre, and a teleport does not count as speed for the doppler pitch. `pos = false` takes a sound out of the world again. Check `kb.supports("positionalAudio")`. The MCP tool `audio_kit` shows this reference and the audio lines of a project.

## Pathfinding (`kb.path`, Lua only, beta 76)

A* on a grid or on waypoints. There is no navmesh: you say what is blocked, the engine finds the way. A search is capped, so it cannot freeze a frame.

```lua
local grid = kb.path.grid({ width = 64, height = 64, cell = 2, x = -64, z = -64 })   -- 64 x 64 cells of 2 units
grid:blockRect(10, 10, 20, 14)               -- a wall, in world units
grid:fill(function(cx, cz, x, z) return heightAt(x, z) > 30 end)   -- or block cells by a rule of your own (heightAt is your function)
grid:cost(0, 0, 4)                           -- a cell that costs 4 times as much to walk (mud)

local path, err = grid:find(npc.x, npc.z, player.x, player.z)   -- err: "no path", "goal blocked", "limit" ...
if path then
  for i = 2, #path do walkTo(path[i].x, path[i].z) end          -- path[1] is where you start
end

local graph = kb.path.graph()                -- waypoints: a road network, a patrol route
local a, b = graph:node(0, 0, 0), graph:node(20, 0, 0)
graph:link(a, b)
local route = graph:find(graph:nearest(npc.x, npc.y, npc.z), b)
```

Rules: a diagonal step never cuts a corner. With `smooth` (default) the path keeps only the corners, and a straight piece never crosses a blocked cell or a cell with a cost above 1. The search is a cheap one on purpose: one search on a 64 x 64 grid is a small part of a millisecond, so search when the target moves, not on every frame. For a big map use a bigger `cell` or search a few characters per frame. Check `kb.supports("pathfinding")`. The MCP tool `path_kit` shows this reference and the `kb.path` lines of a project.

## Navigation meshes (`kb.nav`, Lua and JavaScript, 12.2.0 beta 73)

Bots that walk around walls and buildings and do not get stuck. You give the engine the walkable ground and the solid boxes, it bakes a navmesh on a background thread (Recast) and finds paths on it (Detour). `kb.path` above is the cheap grid search; a navmesh follows the real ground (slopes, low steps, ramps, a roof you can reach), keeps the body of the agent away from walls, and a path is a few corner points.

```lua
local nav = kb.nav.create({ cell = 0.5, radius = 0.4, height = 1.8, climb = 0.5, slope = 50 })
kb.nav.addMesh(nav, { vertices = groundVerts, indices = groundTris })   -- walkable ground: flat lists, x y z per vertex, triangle corners counting from 0
kb.nav.addBoxes(nav, { { pos = { 10, 3, 5 }, size = { 4, 3, 4 }, rot = { 0, 30, 0 } } })   -- walls, buildings: the same boxes as kb.physics.addBoxes (half sizes, degrees)
kb.nav.bake(nav)                                  -- runs in the background and returns at once

local s = kb.nav.status(nav)                      -- s.state: "empty", "baking", "ready" or "failed"; s.progress 0 to 1; s.error when failed
if s.state == "ready" then
  local r = kb.nav.find(nav, { npc.x, npc.y, npc.z }, { player.x, player.y, player.z })
  if r.points then                                -- r.points[i] = { x, y, z }; r.points[1] is where you start; r.length, r.reached, r.ms
    walkTo(r.points[2][1], r.points[2][3])
  else
    -- r.error: "not ready", "start off navmesh", "goal off navmesh", "no path", "bad arguments"
  end
end
```

- `kb.nav.create(opts)`: `cell` (0.5, the size of a cell on the ground; smaller is more exact, bakes slower and uses more memory), `cellHeight` (0.25), `radius` (0.4, the navmesh keeps this far from walls), `height` (1.8, lower space is not walkable), `climb` (0.5, the highest step), `slope` (50, the steepest walkable slope in degrees), `tile` (64, tile edge in cells, 16 to 256), `maxNodes` (4096, search nodes of one path), `minRegion` (8), `mergeRegion` (20), `edgeLength` (12), `edgeError` (1.3), `detail` (true, points follow the ground more exactly). A value out of range is cut to the nearest allowed one. Returns a number, or nothing when the library cannot start.
- `kb.nav.addMesh(nav, { vertices, indices })` and `kb.nav.addBoxes(nav, list)` add geometry (only while no bake runs). Every face that is not too steep is walkable, so the top of a box is walkable like a roof, but a path only goes there when the navmesh has a way up (a ramp, steps).
- `kb.nav.bake(nav)` returns `true` when the bake started and `false` when one already runs. Searches keep working on the old navmesh while a new bake runs; the new one replaces it when it is done. The plugin log shows `nav: bake done` with tiles, polygons, milliseconds and memory.
- `kb.nav.find(nav, start, goal, { extents = { 2, 4, 2 }, maxPoints = 64 })`: positions are `{ x, y, z }` or `{ x =, y =, z = }`; `extents` is the half size of the box that looks for the navmesh around the start and the goal. When the goal cannot be reached, `r.reached` is `false` and the path ends at the nearest point that can be reached.
- `kb.nav.nearest(nav, pos, { extents })` gives the nearest point of the navmesh or `nil`. `kb.nav.randomPoint(nav)` gives a point anywhere, `kb.nav.randomPoint(nav, pos, radius)` one within `radius` of `pos` (or `nil`). `kb.nav.walk(nav, start, goal)` tells if the agent can walk straight there: `{ reached, point }`, where `point` is where the walk ends.
- `kb.nav.clear(nav)` forgets the geometry (the baked navmesh stays), `kb.nav.destroy(nav)` frees the navmesh. A mod that stops frees its navmeshes itself.

Limits: 4 navmeshes per mod, 3 million vertices and 3 million triangles per navmesh, 20000 boxes per call, 512 points per path. A search is small next to a frame, but search when the target moved, not on every frame, and for many bots let a few of them search each frame. A big map wants a bigger `cell`. Check `kb.supports("nav")`.

### Studio navigation, saved bakes, links and zones (12.3.0 beta 43)

Open **Nav** in the Studio's top bar. It shows a top-down map of a saved scene file. **Bake** builds a soldier and a tank navmesh and saves them in `nav/<scene>.json`, apart from the drawings. Draw blocked, mud, water and road zones, jump, ladder and door links, and waypoints. Give objects a role (auto, ground, block, ignore). Mark moving units **ignore**. Bake again after you move things.

```lua
local nav = kb.nav.load("nav/main.json", "soldier")      -- ready at once, no bake at start
local r = kb.nav.find(nav, { 0, 0, 0 }, { 10, 0, 8 })
for _, l in ipairs(r.links or {}) do end                  -- l.kind ("jump", "ladder", "door"), l.from, l.to
kb.terrainDig("terrain/hills.json", 4, 4, 2, 1)
kb.nav.rebake(nav, 4, 4, 3)                               -- only the tiles the circle touches
local graph, ids = kb.path.load("nav/main.json")          -- the waypoints from the Path tool (Lua)
```

- `kb.nav.points(path)` gives `{ points, links }` of the waypoints; the link numbers start at 1.
- `rebake` also works on a navmesh your code built with `addMesh`. It runs on the script thread, so call it after a dig, not every frame.
- A terrain placed with a `rot` is baked unturned. Check `kb.supports("navBake")`.

## Terrain noise (`kb.fnl`, Lua and JavaScript, 12.2.0 beta 74)

Noise for terrain, caves, clouds and textures, by [FastNoiseLite](https://github.com/Auburn/FastNoiseLite) (MIT): OpenSimplex2, OpenSimplex2S, Cellular (Voronoi), Perlin, value and cubic value noise, with fractals (fBm, ridged, ping-pong) and domain warp. It is plain Java inside the app, so nothing is loaded and `kb.supports("fnl")` is `true`. `kb.noise` and `kb.noiseGrid` stay as they are; `kb.fnl` makes other numbers than they do, not the same ones.

```lua
local n = kb.fnl.create({ type = "opensimplex2", seed = 42, frequency = 0.01, fractal = "fbm", octaves = 5, range = "unit" })
local h = kb.fnl.get(n, x, z)                         -- one value on the ground plane (2D, y is up)
local c = kb.fnl.get(n, x, y, z)                      -- 3D: caves, clouds
local heights = kb.fnl.grid(n, { x = 0, z = 0, dx = 2, dz = 2, nx = 128, nz = 128 })   -- a whole grid in one call
-- Lua: heights[j * 128 + i + 1] is the value at x = i * 2, z = j * 2 (i and j count from 0); JavaScript: heights[j * 128 + i]
kb.fnl.destroy(n)                                     -- optional: a mod that stops frees its generators itself
```

```js
const n = kb.fnl.create({ type: "cellular", seed: 7, frequency: 0.02, returns: "distance2sub" });
const cells = kb.fnl.grid(n, { x: 0, z: 0, nx: 64, nz: 64 });   // from QuickJS prefer a grid: every call into the keyboard has a cost of its own
```

- `kb.fnl.create(opts)` gives the generator number. Words are not case sensitive and `_` and `-` are ignored; a word it does not know is an error that lists the right ones. A number that is missing or not finite takes its default. Settings (default first):
  - `type`: `"opensimplex2"`, `"opensimplex2s"`, `"cellular"`, `"perlin"`, `"valuecubic"`, `"value"`. `seed` (1337), `frequency` (0.01).
  - `rotation3d`: `"none"`, `"xy"`, `"xz"`: reduces direction artifacts when a flat plane is sampled in 3D (`"xz"` improves the XZ plane, `"xy"` the XY plane).
  - `fractal`: `"none"`, `"fbm"`, `"ridged"`, `"pingpong"`, `"warpprogressive"`, `"warpindependent"`; the last two only change `warp` (and `grid` with `warp = true`), `get` then gives the plain noise. `octaves` (3, 1 to 16), `lacunarity` (2), `gain` (0.5), `weighted` (0), `pingpong` (2, the strength for `"pingpong"`).
  - Cellular only: `distance`: `"euclideansq"`, `"euclidean"`, `"manhattan"`, `"hybrid"`; `returns`: `"distance"`, `"cellvalue"`, `"distance2"`, `"distance2add"`, `"distance2sub"`, `"distance2mul"`, `"distance2div"`; `jitter` (1).
  - Domain warp: `warpType`: `"opensimplex2"`, `"opensimplex2reduced"`, `"basicgrid"`; `warpAmp` (1, how far a position can move).
  - `range`: `"signed"` (about -1 to 1) or `"unit"` (0 to 1, like `kb.noise`).
- `kb.fnl.get(n, x, z)` gives one value in 2D, `kb.fnl.get(n, x, y, z)` in 3D. `kb.fnl.warp(n, x, z)` gives the position pushed around by the warp settings as a list `{ x, z }` (`kb.fnl.warp(n, x, y, z)` gives `{ x, y, z }`).
- `kb.fnl.grid(n, { x, z, dx, dz, nx, nz, warp })` gives a flat list, row by row (x runs fastest). `x` and `z` are the corner (0), `dx` and `dz` the step (1), `nx` and `nz` the size (whole numbers, at least 1). Add `y`, `dy` (1) or `ny` and the grid is 3D, with the value at `((m * nz + j) * nx + i)` for layer `m`, row `j`, column `i` (add 1 in Lua). `warp = true` pushes every position through the domain warp first. The list is the same kind of list as the one of `kb.noiseGrid`.
- `kb.fnl.destroy(n)` frees a generator. Another mod's generator number, a number that was freed and a number that never existed give `nil` (`false` for `destroy`).

Limits: 8 generators per mod and 262144 values in one grid. The noise works on 32-bit floats, so keep positions below about 100000. A grid is computed in one call on the script thread (for Lua that is the main thread, see `kb.slice`): a large grid with several octaves takes a moment, so cut a big terrain into several grids over several frames. The plugin log prints `fnl: generator`, the time of the first three grids (`fnl: grid 128 x 128 (16384 values), … ms`) and up to three slow grids (50 ms or more). The time on a phone is not known until a mod measures it there.

## Lightmap baker (`kb.bake`, Lua and JavaScript, 12.2.0 beta 77)

Bakes light into pictures once, so the 3D scene only has to draw a picture while playing. A mod describes flat rectangles that get a picture (surfaces), boxes and meshes that block and bounce light, and lights; the baker traces light for every texel of every surface on the processor, on a background thread, in tiles. It never runs while a frame is drawn, and a bake is a "start it and wait" job: a big bake takes seconds to minutes on a phone. Check `kb.supports("bake")`.

```lua
local b = kb.bake.create({ samples = 64, bounces = 2, sky = { top = { 0.45, 0.6, 0.9 }, bottom = { 0.2, 0.2, 0.22 } }, ambient = { 0.03, 0.03, 0.04 } })
-- a floor of 16 x 16 metres: it covers origin + u s + v t and faces the way u x v points (here up). A built-in `plane` of size 16 has the same corners.
kb.bake.addSurface(b, "floor", { origin = { -8, 0, 8 }, u = { 16, 0, 0 }, v = { 0, 0, -16 }, albedo = { 0.8, 0.75, 0.7 }, texel = 0.125 })
kb.bake.addBoxes(b, { { pos = { 0, 1, 0 }, size = { 1, 1, 1 }, rot = { 0, 30, 0 } } }, { albedo = { 0.7, 0.7, 0.7 } })   -- blocks and bounces light
kb.bake.addLight(b, { type = "sun", dir = { -0.4, -1, -0.3 }, color = { 1, 0.95, 0.85 }, intensity = 1.2 })
kb.bake.run(b)                                    -- returns at once
-- later (a timer, or each frame):
local s = kb.bake.status(b)                       -- s.state: "empty", "baking", "ready", "failed" or "cancelled"; s.progress 0 to 1
if s.ready then
  local path = kb.bake.texture(b, "floor")        -- the picture is now known to the 3D scene; use it as material = { texture = path, unlit = true } on a plane
  kb.bake.save(b, "floor")                        -- keep it in the mod's files, so the next start can skip the bake
end
-- next start: local path = kb.bake.load("floor")  (nil when nothing was saved)
```

- `kb.bake.create(opts)`: `samples` (64, paths for the bounced light of each texel, 1 to 4096), `bounces` (2, 0 to 8; 0 means only the light of the lights, with shadows), `threads` (0 = all cores but one, 1 to 8), `smooth` (1, passes of a 3 x 3 blur on the bounced light only, 0 to 4), `sky = { top, bottom }` (the light a path finds when it leaves the scene), `ambient` (flat light added everywhere), `exposure` (1, 0 to 16).
- `kb.bake.addSurface(b, name, { origin, u, v, albedo, texel })`: the name uses Latin letters, digits, `-` and `_`. The picture is the rectangle's colour (`albedo`, 0 to 1) times the light that reaches it, times `exposure`, cut at 1. Its size is the length of `u` and `v` divided by `texel` (0.25), rounded up to a power of two between 4 and 1024; `width` and `height` set the texels yourself. Texel (0, 0) is at s = 0, t = 0. A surface also blocks light for the other surfaces.
- `kb.bake.addBoxes(b, list, { albedo })` (the same boxes as `kb.physics.addBoxes`: `pos`, half sizes `size`, `rot` in degrees) and `kb.bake.addMesh(b, { vertices, indices, albedo })` (flat lists, indices counting from 0) add things that block and bounce light. Faces are lit from both sides.
- `kb.bake.addLight(b, { type, ... })`: `type = "sun"` with `dir` (the way the light travels), or `type = "point"` with `pos` and `range` (0 fades with `1 / (1 + d^2)`, like the 3D scene). `color` and `intensity` as in the scene. Up to 8 lights. Adding things only works while no bake runs.
- `kb.bake.run(b)` returns `true` when the bake started and `false` when one already runs. `kb.bake.cancel(b)` stops it at the next tile (state `"cancelled"`). `kb.bake.status(b)` also gives `ms`, `rays`, `mrays` (million rays a second), `triangles`, `threads`, `surfaces` and `error`. The first finished status is written to the plugin log with the time and the rays a second.
- `kb.bake.texture(b, name)` gives the path of a finished picture (`nil` when the bake is not ready); `save` and `load` keep a picture as `bake_<name>.png` in the mod's files (they count against the mod's file quota). `clear(b)` forgets everything, `destroy(b)` frees the bake. A mod that stops frees its bakes, and a bake that is running stops at its next tile.

The same numbers always give the same picture, whatever the number of threads. Limits: 4 bakes per mod, 32 surfaces, 1,048,576 texels in all (a 1024 x 1024 picture is the whole budget), 400,000 triangles (surfaces, boxes and meshes together), 8 lights, 20000 boxes per call. The tracer is plain C++ with no third-party code, loaded the first time a mod calls it.

## Save data (`kb.saves`, Lua and JS, beta 76)

```lua
kb.saves.save("run1", { level = 3, hp = 40, items = { "key", "map" } }, "Level 3")
local d = kb.saves.load("run1", { level = 1 })        -- the fallback when there is no such slot

local place = kb.saves.highScore("lap", 28.5, { name = "Ann", lower = true })   -- 1, 2, 3 ... or 0
for i, e in ipairs(kb.saves.highScores("lap")) do print(i, e.score, e.name) end

local text = kb.saves.exportText()                     -- every slot and board as one text
kb.saves.importText(text)                              -- keeps the newer save of each slot
```

Slots and boards live in a separate file that Android's backup includes, so progress can survive a reinstall. A name is 1 to 40 letters, digits, space, `.` `_` `-`. A value is up to about 256 KB and a plugin has at most 100 slots and boards. The format is the same for JavaScript and Lua plugins. `kb.storage` stays the simple store for settings. Check `kb.supports("saveData")`. The MCP tool `read_saves` lists the slots and boards of a project and shows the data of one slot, so you can see what a game really saved.

## Animation state machines (`anim = { machine }`, beta 77)

A small state machine on top of the clips of a skinned model: states that play one clip or blend several by a number, transitions that fade when a rule holds, and layers that play on some bones only. The game does not call anything per frame except to send numbers (`anim = { params = { speed = 2.4 } }`, `anim = { trigger = "jump" }`); the renderer asks for the pose when it draws. The full syntax and an example are in PLUGINS.md ("Animation state machines").

- Limits: 4 layers, 16 states and 64 transitions per layer, 8 clips in a blend state, 16 parameters, 4 states at the same time in a layer while fades overlap. A bad definition is cut down to these, and the log says what was dropped.
- Log lines: `anim: machine with N layers ...`, the first 12 changes of state, and every mistake in a definition.
- Studio: the Inspector shows the current state under the clip chips.
- MCP: `anim_kit` (reference, and the machine lines of a project) and `check_anim` (plays a definition against a list of events and prints the states over time).
- Tested on a computer: 16 tests on the machine (blend weights, fades, exit rules, triggers, layers with masks, limits). Not tested: the wiring into the renderer on a phone.

## 3D particles (`particles`, beta 77)

Emitters in a scene patch. The engine keeps the particles in pools made once, so there is no script call and no garbage per particle, and it draws them through the instanced path as camera-facing quads. The syntax and the fields are in PLUGINS.md ("3D particles").

| | Low | Medium | High |
|---|---|---|---|
| Emitters | 16 | 16 | 16 |
| Particles per emitter | 64 | 128 | 256 |
| Particles in a scene | 160 | 400 | 800 |
| Spawn rate | 50% | 80% | 100% |

- Why caps: the likely cost on a cheap phone is overdraw (big see-through quads on top of each other), not the processor. So the caps follow the quality tier from beta 69, the quads are small by default, there is no additive blending, and a governor thins the spawn rate when the particles cost more than about 2 ms of processor time a frame.
- Log lines: `particles: emitter smoke ...` when one starts, a note when a cap cuts a request, and a note when the governor thins or restores the rate.
- MCP: `particle_kit` (reference, and the particle lines of a project) and `check_particles` (simulates emitters for a few seconds on each tier and prints how many would be alive).
- Example: "Particle stress test" (assets/examples/particles_stress.lua), with sliders for emitters, rate, size and shape.
- Tested on a computer: 27 tests on the pools, the caps, the governor, the sprites and the patch rules. Not tested: the drawing on a phone, and the draw cost, which is not measured at all yet. The caps are a first guess, to be set with the stress test on the Redmi 9C.
- Not covered: particles are not saved in scene files, are not shown in the Studio's CPU preview, and are not drawn on the old drawing path (Diagnostics).

## MCP Play and Stop (`play_project`, `stop_project`, beta 78)

An AI assistant connected through MCP can try a project the way a player would: press Play in the Studio, let it run, read the log, and Stop.

- `play_project` presses Play for up to 30 seconds (the default and the most) and presses Stop by itself when the time is up. The Studio has to be open on that project with its Scene tab on screen, because a game runs only there; the tool never opens anything in the background. It needs the Write switch.
- `stop_project` ends a run that `play_project` started and says whether anything is playing. It does not need the Write switch.
- Only a run started over MCP is ended by MCP. A Play you press yourself in the Studio is left alone (`E_BUSY`), and the time limit never stops a session that is not the one it started.
- A run ends by itself when the time is up, when `stop_project` is called, when the MCP switch is turned off, or when you press Stop in the Studio.
- Log lines in the project's own log: `mcp: play requested (N s limit)`, `mcp: play started, it stops by itself after N s`, `mcp: play stopped (why) after N s`, and `mcp: play ended after N s (stopped in the Studio)`.
- Errors: `E_WRITE_OFF` (Write is off), `E_NOT_OPEN` (the Studio is not open on that project or its Scene tab is not showing), `E_BUSY` (something is already playing), `E_ARGS` (seconds outside 1 to 30). The full list is in docs/MCP.md.
- Tested on a computer: 15 tests with a fake Studio and a fake clock (Write switch, Studio not open, time limit, early stop, your own session left alone, switch off). Not tested: the real Studio on a phone.

## Launching PocketLight (beta 79)

The PocketLight button on Plugins and mods plays a short intro and opens the Studio start screen (templates and projects). There is no separate PocketLight page and no alpha warning. A game's 3D layers that stand over the keys are removed when the game's screen closes; see `screen closed:` in the plugin log.

The rendering test switches no longer exist: 60 fps layers, 16 bit lighting, fast sun shadows, four lights at most, skip and sort objects and a physics world made ahead are always on. A layer is always drawn at the scale its plugin asks for, the resolution governor is always allowed to step it down, and the quality tier (Diagnostics, Graphics quality) is the way to change how heavy it is.

## Full screen (beta 80)

The intro, the start screen and the landscape Studio hide the status bar and the navigation bar while they are open. A swipe from the edge of the screen shows the bars for a moment. The bars come back when PocketLight closes.

## Import model (12.2.0 beta 4)

The Files tab of the Studio has an **Import model** button. Pick every file of a model at once: a `.glb`, or a `.gltf` with its `.bin` and pictures, or a `.obj` with its `.mtl` and pictures. The files go into `models/`, one file up to 4 MB, up to 24 files in one pick. A project keeps them inside itself as base64 text, so use **Pack models** afterwards as before.

- **Names.** A file name is made of letters, digits, `_` and `-` and one dot. `my model (1).GLB` becomes `my_model__1.glb`. A name that is renamed is also renamed inside the `.gltf`, `.obj` and `.mtl` files that name it, so the model still finds its `.bin` and pictures. Two files with the same name get `_2`, `_3`.
- **The report.** Before anything is written, the engine's own loader (`ObjParser`, `GltfParser`, the code a game uses) reads each model and the dialog shows triangles, vertices, parts, materials, bones, clips (with their length), pictures (with their size), the size in units (x, y, z) and the files the model asks for and the project does not have. A model it cannot read has no Import button and the dialog says why.
- **Warnings.** They are rules of thumb for a Redmi 9C, not measurements. The Cost panel of the Scene tab shows what a model really costs. 5,000 triangles or more: a lot if the model is placed many times. 20,000 or more: heavy. More than 64 bones: the model is drawn in its rest pose and does not animate. A longest side over 30 units (a model made in centimetres): add `scale: 0.01`, or `fit: <size>`, to its entry in `models`. A longest side under 0.1: add `fit`. A picture over 1024 pixels: about width x height x 4 bytes of graphics memory as a plain picture. A file over 1 MB: it makes the project slower to open and save.
- **Licence.** For a model you did not make, fill in licence, author and source. They are written to `models/<name>.license.json` (`{ "format": "kb-model-credit", "version": 1, "model": ..., "license": ..., "author": ..., "source": ... }`, only the fields you filled in). A model without a stated licence should stay out of a project you share. Not built yet: listing these on the Licenses screen.
- **Replacing.** A file that is already in `models/` is replaced, and the dialog marks it in red before you press Import. Nothing is saved until the project is saved, like every other Files tab change.
- **Log.** The Log tab shows `import: N files into models/ (...)` and one line per model (`import: models/fox.glb 1728 triangles, 24 bones, 3 clips, 1 warnings`).
- **MCP.** `model_info` (read, no Write switch) reports the same numbers for the models already in a project, and (12.2.0 beta 61, on a phone) a line with the triangles each lower-detail level of the model would have in a game. `import_model` (needs Write) adds files sent as base64 or text, reads them first, refuses a model that cannot be read, keeps the old project for undo, and with `dry_run: true` shows the report and saves nothing. One call carries about 700 KB of files (the request body is limited to 1 MB); a bigger model goes in with the button. Errors: `E_WRITE_OFF`, `E_ARGS` (bad files, a model that cannot be read), `E_NOT_FOUND`. The full text is in docs/MCP.md.
- **Tested on a computer** (the Test model import workflow, started by hand): file names, PNG and JPEG sizes read from the header, `putBytes`, an `.obj` read with the engine's parser, a broken `.glb` coming back with an error, renamed files renamed inside a `.gltf`, the credit file, both MCP tools with a fake writer (save, dry run, Write switch off, unreadable model, bad arguments), and docs/MCP.md against the tool list. **Not tested:** the dialog on a phone, a real `.glb` (such as the Fox), a model over 1 MB, and the warning limits against real frame times.

## Textures (12.2.0 beta 5)

The Files tab of the Studio has a **Textures** button. It opens one screen for pictures.

- **Preview sphere.** A lit sphere shows the picture you pick, a colour that multiplies it, a smoothness slider and an emission colour. It follows the maths of the game's fragment shader (colour times picture, ambient plus light, a Blinn-Phong highlight, emission added) with the renderer's defaults (specular 0.2, shininess 32). It is a drawing, not the real renderer: the light is fixed and the sphere is seen from the front. Smoothness 0 to 1 is the shininess 1 to 512 on a square scale; the screen shows the real number. These settings are a preview only: the sphere's colour, smoothness and emission are not written to an object. What goes onto an object is the picture, from the Scene tab (see "Picture on an object and material slots", 12.2.0 beta 6).
- **What a picture costs.** For a `.png` or `.jpg` the screen shows the size in pixels, the file size, the memory as plain RGBA without mipmaps (4 bytes a pixel), what ETC1 would take (only for a picture without transparency), and whether it has transparency. Warnings are rules of thumb for a Redmi 9C, not measurements: more than 1024 pixels on a side, a size that is not a power of two, a file over 1 MB, and transparency (ETC1 has no alpha; ETC2 and ASTC copies of such pictures were never checked). A `.webp` is listed but its size is not read.
- **Resize.** Offers 1024, 512, 256 and 128 pixels (only sizes smaller than the picture) and saves a smaller PNG beside the original, for example `textures/brick_512.png`. It never replaces the original. A picture over 16 million pixels is refused.
- **Add pictures from the phone.** Pick `.png`, `.jpg`, `.jpeg` or `.webp` files (up to 4 MB each, 12 at a time). The screen shows the report first; **Add** puts them into `textures/`. A name that is taken gets `_2`, `_3`.
- **Create.** *Flat colour* and *Gradient* (top to bottom or left to right) make a PNG of 64 to 512 pixels. *Paint* is a small canvas (32, 64 or 128 pixels) with a brush (1, 3 or 7 pixels), fill, eight colours and a `#RRGGBB` field, undo (12 steps), clear, and a 2 x 2 tile preview to see seams. Each one saves a PNG into `textures/`.
- **Nothing is saved until the project is saved,** like every other Files tab change.
- **Log.** The Log tab shows `texture: added textures/brick.png (12 KB)`, `texture: made flat textures/flat.png (1 KB)`, `texture: resized textures/brick.png to 512 textures/brick_512.png (...)`, `texture: painted ...`.
- **MCP.** `texture_info` (read, no Write switch) gives the same numbers for the pictures of a project. `make_texture` (needs Write) makes a flat or gradient PNG of 4 to 1024 pixels a side, by default in `textures/`; it does not replace a file unless `replace: true`, and undo brings the old project back. Both are in `docs/MCP.md`.
- **Tests.** `TextureToolsTest` and `McpTextureToolsTest` are written (the PNG writer, the size and transparency read from headers, the warnings, the flat and gradient makers, the file names, resize, the paint canvas, the sphere preview, and both MCP tools with a fake writer). The manual workflow **Test textures** runs them with `McpDocsTest` (docs/MCP.md must match the tools). **Not done yet:** that workflow has not been run on GitHub, the Textures screen has not been compiled as an Android app, and nothing was tried on a phone.

## Picture on an object and material slots (12.2.0 beta 6)

Both ways of putting a picture from the Textures screen into a scene are built. Both work in the Scene tab of the Studio, on the selected object, and both are kept by **Save scene**.

- **Picture on the selected object.** The object's properties have a **Picture** row: *model's own* (no override), *none* (no picture), and one chip for each picture of the project (`textures/` first). Tap one and the object gets it at once. It writes `"material": { "texture": "textures/brick.png" }` on the object. A picture that is new in the project (made or added in the Textures screen) is shown by the scene after **Update plugin** installs it; the choice is kept either way.
- **Material slot.** The properties also have a **Material slot** row, for an open scene file. *Save as slot* keeps the selected object's material (picture, colour and the rest) under a name in the file's `materials`. A slot name appears as a chip on every object: tap it and the object uses that slot. Saving with the name of an existing slot changes the slot, and every object that uses it changes too. Changing an object's picture or colour by hand lets that object go of the slot. The file format is in section 5a.
- **Objects of a map.** An object that comes from a linked map is not written into the scene file, so it cannot take a slot. The Studio says so. (A picture or colour on such an object is not kept either; that was already so for colour.)
- **Log.** The Log tab shows `texture: wall1 <- textures/brick.png`, `texture: wall1 uses slot brick`, `texture: slot brick made from wall1`.
- **MCP.** `scene_materials` (read, no Write switch) lists the slots of a scene file (picture, colour, how many objects use each) and the objects that have a picture or a slot. `set_object_texture` (needs Write) puts a picture of the project on one object, or `""` for none, or `reset` for the model's own; an object that used a slot takes the slot's values first and lets go of it. `set_material_slot` (needs Write) makes or changes a slot (`texture`, `color`, `emissive`, `shininess`, `specular`; fields not sent stay) and can hand it to objects with `objects`. Both write tools have `dry_run`, keep the old project for undo, and write the scene file in the Studio's layout. They change only objects the scene file itself lists. All three are in `docs/MCP.md`.
- **Tests.** `SceneMaterialSlotsTest` (a slot read, written back, let go of when changed by hand, unknown names, the text edits and the file check) and `McpMaterialToolsTest` (the three tools with a fake writer, Write switch off, dry run, bad arguments) are written. The manual workflow **Test materials** runs them with `McpDocsTest` and `SceneFileTest`.
- **Not done.** Nothing here has been compiled as an Android app, run on GitHub or tried on a phone. `docs/MCP.md` was written from the tool list by a script that reproduces the existing `texture_info` and `make_texture` entries exactly, but `McpDocsTest` has not run on it. Not built: a `kb.supports` flag for slots, a UI to rename or delete a slot (an MCP call or the file text does it), applying the sphere's colour, smoothness and emission from the Textures screen, and slots for the objects of a map.

## Textures screen (12.2.0 beta 7)

- Textures screen laid out like an editor: preview and picture thumbnails on the left, material settings on the right (one column in portrait).
- New floor preview next to the sphere, with 1x and 3x repeat (preview only). The first picture is selected when the screen opens.

The previews are drawings, not the real renderer. No MCP change: `texture_info` and `make_texture` work as before.

## Textures layout (12.2.0 beta 8)

- Textures screen redone in an editor style: toolbar, scene view, Inspector on the right and a Project strip below. The page no longer scrolls; only the Inspector and the paint tools do when they do not fit.

## Studio look (12.2.0 beta 9)

- The landscape Studio has an editor look: grey panels, square corners, smaller text and attached tabs.
- Textures moved to the Studio's top toolbar.

## Import model goes into the scene (12.2.0 beta 10)

- **Toolbar.** **Import model** is in the top toolbar of the landscape Studio, next to Textures. In the portrait Studio the button stays in the Files tab. The dialog is the same as in beta 4.
- **Into the scene.** After **Import**, every model that was not in `models/` before is put into the scene, one at a time, in the middle of the Scene view (the same code as dragging it from the Project panel, so it lands on the floor and snaps if Snap is on). With a scene file open, the model and the object are written into the file's text (**Save scene** keeps them). With the plugin's own scene made by code, the model and the object are written into the code and **Save & Run** loads them; this needs the code switch of the Scene tab to be on. A model that replaces a file already in `models/` is not added again.
- **Seen at once.** The imported files are handed to the Studio's renderer, so a scene file shows the model without **Update plugin**. The plugin itself still needs **Update plugin** (or Save & Run) to have the files.
- **No scene open.** The Scene tab says so, and the model stays in `models/`. It is not kept for a scene opened later.
- **Log.** The Log tab shows `import: models/fox.glb: <what happened>` for each model, or `import: no scene is open, so the model was not added to one`.
- **Not built.** An MCP option to add the model to a scene (`import_model` only copies files), a choice of where the model lands, and an undo for the add other than the Studio's own undo.
- **Tested.** Nothing: not compiled as an Android app, no unit test was run for this change, and nothing was tried on a phone.

## Material shaders (12.2.0 beta 11)

A material may name its own shader: a text file of the project that decides the colour of the surface before the engine lights it.

```json
{ "id": "crate", "model": "box", "material": { "shader": "shaders/pulse.frag" } }
```

`shader` works in an object's `material`, in a material slot (`materials`) and in a `kb.scene` patch. It must be a project path that ends in `.frag` or `.glsl`; any other value is dropped.

- **The file.** One function, nothing else is required:

  ```glsl
  vec4 shade(vec4 base, vec3 world, vec3 normal, vec2 uv, float time)
  ```

  `base` is the colour before lighting (the object's colour times its picture), `world` and `normal` are the position and the direction of the surface in the world, `uv` is the picture coordinate and `time` is seconds (it starts again every hour). Return the colour to light. The lights, the sun shadow, the reflection, the emission, the fog and `alphaCut` stay the engine's, so the object still looks lit and sits in the scene.
- **Do not write** `#version`, `main` or your own `uniform float uTime`: the engine writes the header and declares `uTime`. The file is at most 16000 characters. You may add your own helper functions and constants before `shade`.
- **Example** (a crate that pulses orange):

  ```glsl
  vec4 shade(vec4 base, vec3 world, vec3 normal, vec2 uv, float time) {
    float pulse = 0.5 + 0.5 * sin(time * 3.0);
    vec3 tint = mix(base.rgb, vec3(1.0, 0.3, 0.1), pulse * 0.6);
    return vec4(tint, base.a);
  }
  ```
- **Cost.** From 12.2.0 beta 75 solid objects that share a model, a picture and a shader file are drawn together in instanced groups; before that, and for see-through objects, an object with a shader is drawn on its own, so give shaders to a few objects. It still casts a shadow like any object, and it receives the sun shadow because the lighting is the engine's. `highp` and `discard` in the file are fine but cost time on the Redmi 9C.
- **Errors.** A shader that does not exist, does not pass the text check or does not compile is written to the Log tab once, for example `scene: shader shaders/pulse.frag did not compile: ERROR line 3: ...` (the line is the line of your file). The object then keeps the built-in look. A new version that does not compile leaves the last version that did.
- **When a change shows.** The engine reads shader files when the plugin is updated, like models and pictures: save the file, then **Update plugin** or **Save & Run**. Typing with a live preview is not built yet.
- **MCP.** `check_shader` (read) checks the text of a shader file or of code you send. `set_object_shader` (needs Write) puts a shader file on one object of a scene file, or an empty string takes it off. The shader file itself is written with `write_file`. Both are in `docs/MCP.md`, and `scene_materials` now shows the shader of a slot or an object.
- **Not built.** A shader button in the top toolbar and an editor with the scene next to it (beta 12), the node graph (beta 13), a `kb.supports` flag, shaders in instanced groups, a shader for the sky or a GL layer through a material, and a `shader` argument for `set_material_slot` (a slot can hold one when the scene file text says so).
- **Tested.** Nothing was compiled as an Android app, no unit test was run for this change, and nothing was tried on a phone. `ShaderHookTest` and `McpShaderToolsTest` are written; the manual workflow **Test shaders** runs them with `McpDocsTest` and `SceneFileTest`. `docs/MCP.md` was written from the tool list by a script that reproduces an existing entry exactly, but `McpDocsTest` has not run on it.

## Shader editor (12.2.0 beta 12)

The code version of the shader editor. It edits the shader files of beta 11 (see Material shaders above) with the real scene next to it.

- **Open it.** In the landscape (docked) Studio of a project you can edit, press **Shader** in the top toolbar (next to Textures and Import model). The scene stays on the left; the editor is on the right. The Hierarchy, Inspector and Project panels give way while it is open. Press **Shader** again or the close button to bring them back. The portrait Studio has no shader editor.
- **Files.** Every `.frag` and `.glsl` file of the project is a tab. A project with none shows how to start one: make `shaders/pulse.frag` in the Files tab with the function `vec4 shade(vec4 base, vec3 world, vec3 normal, vec2 uv, float time)`.
- **Live.** 0.3 s after the last key the typed text is given to the scene (as a painted terrain is) and the scene draws again. The scene shows the file only on an object whose material names it (`"material": { "shader": "shaders/pulse.frag" }`). If the typed text does not compile, the renderer keeps the last version that did, or the built-in shader if none ever did.
- **Into the project.** 1.5 s after the last key the text is written into the project in the Studio. It is not installed by that: Save & Run or Update plugin installs the project, as for any file. The text also goes into the project when another shader file is picked or the editor closes. The label under the title says "in the project" or "not in the project yet".
- **Problems.** The text check (`ShaderHook.check`) shows at once. When the scene has drawn the typed text, the phone's compiler answer replaces it: the problems come with their line of your file, a red gutter number for an error, an orange one for a warning. Tap a problem to put the cursor on its line. A line the engine writes itself (not part of your file) is shown without a line number.
- **Time.** A shader that reads its `time` argument or `uTime` keeps the scene drawing every frame, so it animates in the editor and in the game.
- **Keys.** A row above the code has tab, brackets, `;`, `=`, operators, `vec3`, `vec4`, `float` and `time`.
- **Log.** A shader that does not compile is written to the Log tab once, as in beta 11.
- **MCP.** `shader_status` (read-only) says what the phone's compiler did with a shader file: compiled and linked, or the problems with their lines. The phone compiles a shader the first time a scene draws an object that names it, so the Scene tab of the Studio must be open on that scene (or the plugin running) first. The answer is for the text tried last, and the Studio forgets it when it closes. Reading and writing the shader file itself is `read_file` and `write_file`; `check_shader` still reads the text only.
- **Not built.** A node graph (beta 13), colours for the code, completion, starter shaders, a button that makes a shader file, the shader editor in the portrait Studio, and a `kb.supports` flag.
- **Tested.** Nothing was compiled as an Android app, no unit test was run for this change, and nothing was tried on a phone. `McpShaderToolsTest` has the new tool in its list assertion. There is no test of `ShaderStatus`, `StudioShaders`, `ShaderHook.problems`, `ShaderHook.usesTime` or the editor panel. `docs/MCP.md` was changed by hand to match `McpDocs.render` and is not checked by `McpDocsTest`.

## Shader node graph (12.2.0 beta 13)

A shader can be made by a graph of nodes instead of typed code. The graph is a file beside the shader it makes: `shaders/<name>.graph.json` makes `shaders/<name>.frag`. The editor writes the `.frag` again at every change of the graph, so the engine only ever sees an ordinary shader file (see Material shaders above): a bad graph can do no more than a bad shader can.

- **Start.** In the shader editor press **+ New graph**. It makes `shaders/graphN.frag` and `shaders/graphN.graph.json` (the first free N) from a starter graph: the picture mixed half and half with a colour. No file that exists is changed.
- **Two views.** For a shader a graph makes, the editor has **Graph** and **Code**. The Code view shows the text the graph made and is read only. To write the code yourself, delete the graph file in the Files tab; the `.frag` then opens as ordinary code. A graph file that cannot be read is not used: the editor says why and edits the `.frag` as code.
- **Nodes.** `picture` is the object's own colour and picture before lighting (`base.rgb`, the same `base` that `shade` gets; a picture of your own choice needs a sampler in the renderer and is not built). `colour` has r, g, b. `time` is seconds. `multiply` and `add` have a and b. `mix` has a, b and t. `output` takes the colour; every graph has exactly one. A number next to a colour is used for each of r, g and b. An input with no wire uses the number shown in its node; an output with no wire shows the object's own colour. The alpha stays the object's own. At most 40 nodes.
- **Moving around.** Drag the empty space to move the view. Drag the title of a node to move it; tapping a title picks the node (**Delete** then works; the output cannot be deleted). **+ Node** adds a node.
- **Wiring.** Tap the dot on the right of a node (it lights up), then a dot on the left of another node. An input takes one wire; a new one replaces the old. Tap a joined dot on the left to cut its wire. A wire that would make a loop is refused, and the line under the buttons says so.
- **Live.** The shader text goes to the scene and into the project exactly as typed code does in beta 12 (scene after 0.3 s, project after 1.2 s, and when the file is changed or the editor closes). The graph file is written together with the `.frag`, in one step. The state line and the problem list of beta 12 show above both views.
- **Time.** A graph whose time node reaches the output makes a shader that reads `time`, so the scene is drawn every frame. A time node that leads nowhere is not written into the shader.
- **MCP.** `shader_graph` (read-only) shows the nodes and wires of a graph, its file and the shader text it makes, or what a graph you send would make. `write_shader_graph` (needs Write, has a dry run) saves a graph and its shader in one undo step; it checks the graph like the editor does and never replaces a shader that no graph made. Both are in `docs/MCP.md`.
- **Log.** Making a graph in the editor writes `shader graph: made …` to the Log tab. A graph shader that does not compile is reported like any shader (beta 11).
- **Not built.** More nodes (noise, gradient, water, dissolve), a picture of your own choice, a material list, a warning for a slow shader, a button to put a graph shader on an object (name it in the scene file or use `set_object_shader`), turning a hand-written shader into a graph, undo inside the graph editor, and the portrait Studio.
- **Tested.** Nothing was compiled as an Android app, no unit test was run and nothing was tried on a phone. `ShaderGraphTest` is written (the generator, the editing rules, the file format and both MCP tools) and runs in the manual workflow **Test shaders**. `docs/MCP.md` was written from the tool text by a script that reproduces an existing entry exactly, but `McpDocsTest` has not run on it. The graph canvas itself (gestures, layout, the number boxes) has no test.

## Shader graph: more nodes and an alpha socket (12.2.0 beta 14)

Four new nodes for the shader graph of beta 13 (see Shader node graph above) and an alpha socket on the output. Everything else works as in beta 13; a graph file from beta 13 opens as before.

- **Noise.** Input `scale` (a number, default 5). Gives out a soft random pattern (value noise) of the picture coordinate times `scale`, 0 to 1. The shader file gets two small helper functions (`kbHash`, `kbNoise`) before `shade`, once, only when a noise node leads to the output.
- **Gradient.** No inputs. Gives out `uv.y`: 0 to 1 along the v direction of the picture. Which way that is on screen depends on how the model's picture coordinates run.
- **Water.** Inputs `scale` (default 6) and `speed` (default 1). Gives out `0.5 + 0.25 * sin(uv.x * scale + time * speed) + 0.25 * sin(uv.y * scale * 1.3 - time * speed * 0.7)`, 0 to 1, a moving wave pattern. A graph that reaches a water node reads the time, so the scene is drawn every frame (a water node that leads nowhere is not written).
- **Dissolve.** Inputs `value` (default 0.5) and `amount` (default 0.5). Gives out `step(amount, value)`: 1 where `value` is at least `amount`, otherwise 0. Wire a noise into `value` and the dissolve into the output's `alpha`; change `amount` to move the edge.
- **Output alpha.** The output has a second socket, `alpha`. Nothing wired: the object's own alpha (`base.a`), as in beta 13. A colour wired into it uses its first channel. **The engine only drops a pixel whose alpha is below the material's `alphaCut`, so a dissolve cuts nothing while `alphaCut` is 0.** Set `alphaCut` on the material, for example `{ "shader": "shaders/graph1.frag", "alphaCut": 0.5 }`. When the alpha is wired, the made shader text has a comment that says so. On an object the engine draws as solid, the alpha only matters for the `alphaCut` test. The engine blends only the objects it draws as translucent (`Scene3dRenderer.kt` turns `GL_BLEND` on for them); what a graph alpha does on such an object was not looked at and was not tried.
- **Cost on the Redmi 9C.** An object with `alphaCut` above 0 costs what any `alphaCut` costs (the engine's own alpha test). Noise does four hashes for each pixel and water two `sin`; neither is measured on the phone.
- **MCP.** No new tool. The text of `shader_graph` (and so `docs/MCP.md`) lists the new kinds, their inputs and the alpha input; `write_shader_graph` accepts them.
- **Log.** No new line. A graph made in the editor still writes `shader graph: made …`, and a graph shader that does not compile is reported like any shader (beta 11); `shader_status` shows what the phone's compiler did.
- **Not built.** A material list, a warning for a slow shader, a picture of your own choice, nodes that take a position other than `uv`, a checked see-through (blended) alpha, and a button that sets `alphaCut` for you.
- **Tested.** Nothing was compiled as an Android app, no unit test was run and nothing was tried on a phone. New tests are in `ShaderGraphTest` (run by the manual workflow **Test shaders**). `docs/MCP.md` was changed by the same text replacement as the tool text, and `McpDocsTest` has not run on it. The graph canvas rows have no test. The noise has not been seen on the Redmi 9C.

## Material list (12.2.0 beta 15)

The shader editor (the **Shader** button of the docked Studio) has a **material list** on its left, like the material list of Unity. A **Materials** button in the title bar of the editor hides and shows it.

- **What it lists.** The scene file that is open in the Scene tab (open one in the Files tab; with no scene file open the list says so). Under **Slots** are the material slots of the file (the `materials` table) with the shader each names and how many objects use it. Under **Objects** are the objects the file itself lists, each with the slot it names and the shader that applies to it. An object of a linked map is not in the scene file, so it is not in the list. Up to 300 objects are shown; the rest are counted.
- **Pick a row.** Tap a slot or an object to pick it (it is marked). If the row has a shader file, that shader opens in the editor. A slot and an object can both be picked, one of each; the buttons below act on the row that was tapped last.
- **+ Material.** Makes a slot that names the shader that is open in the editor, with the first free name `material1`, `material2` and so on, and picks it. At most 32 slots a file, as for `set_material_slot`.
- **Use shader.** Puts the open shader on the picked slot (every object that names the slot gets it) or on the picked object. An object that named a slot takes the slot's values as its own first and lets go of the slot; the slot itself is not changed (the same rule as `set_object_shader`).
- **No shader.** Takes the shader off the picked slot or object.
- **To slot.** Makes the picked object name the picked slot. The values the object had of its own are replaced by the slot.
- **Where the change goes.** Into the scene text the Scene tab shows, as a change in the Inspector does: the scene changes at once, and **Save scene** writes it into the project. The buttons are off when the Studio cannot be edited (a built-in plugin).
- **MCP.** The existing write tool `set_material_slot` has a new `shader` argument (a shader file of the project; an empty string takes the shader off the slot). The file must be in the project and pass `check_shader`, as for `set_object_shader`. It needs the Write switch, has a dry run and keeps the old project for undo. The read tool `scene_materials` already showed a slot's shader. `docs/MCP.md` has the new text.
- **Log.** Every change from the list writes a line that starts with `materials:` to the project's Log tab (the same text as the summary the MCP tools give).
- **Not built.** A warning for a shader that would be slow on the Redmi 9C, a button that makes a new slot with colour or picture fields, renaming or deleting a slot, a list for a scene that is not open in the Scene tab, and objects of a linked map.
- **Tested.** Nothing was compiled as an Android app, no unit test was run and nothing was tried on a phone. New unit tests are `MaterialListTest` and two tests in `McpShaderToolsTest` (run by the manual workflow **Test shaders**). `docs/MCP.md` was changed by the same text replacement as the tool text, and `McpDocsTest` has not run on it. The list and its buttons (`PluginStudioMaterials.kt`) have no test.


## Mesh editor and slow-shader warnings (12.2.0 beta 16)

The **Mesh** button of the docked Studio opens an editor that makes low poly models.

- **Shapes.** Box, Cylinder (8 sides), Wedge and Plane, each 1 unit big.
- **Picking.** Tap a face. **Multi** picks several, **Piece** picks everything joined to the picked faces, plus **All** and **None**. One finger turns the view, two fingers zoom, **Frame** centres on the picked faces.
- **Tools.** Move and scale by buttons, extrude out or in, delete, and 12 colours. Undo and redo keep 60 steps.
- **Files.** Save writes `models/<name>.glb` and `models/<name>.mesh.json`. It does not replace a `.glb` that this editor did not make. Save the project afterwards to keep the files.
- **Not built.** Vertex editing, bevel and loop cut, a lit real-engine preview (the editor still paints with its own software view), animation, textures.
- **Turn, Mirror, Array (12.2.0 beta 32).** **Turn** rotates the picked faces by 5, 15, 45 or 90 degrees a tap round the middle of the picked faces, so a box turned 30 degrees round x is a sloped plate. **Mirror** copies the picked faces across the x, y or z plane through the origin; the copy is a mirror image whose faces still look outwards, and points on the plane are shared so the halves join. **Array** makes 2, 3, 4 or 8 pieces in all, each one step further (the Step row sets the distance) in the direction you tap.
- **Parts (12.2.0 beta 32).** A part is a named group of faces with a pivot. A model always has the part `body`. A chip for each part picks its faces, and new shapes go into the chosen part (tapping a face chooses its part). **New part** makes a part from the picked faces, **Move picked here** puts picked faces into the chosen part, **Pivot** puts the pivot in the middle, at the bottom or on the origin of the part, and **Sits on** chooses the parent part. A pivot shows as a small cross, orange for the chosen part. In the `.glb` every part is one node: it turns round its pivot and its parent part carries it. A model with one part is one node as before. Moving, scaling or turning every face of a part moves its pivot with it.
- **Views, handles and a reference picture (12.2.0 beta 33).** The **View** buttons look at the model from the Front, Back, Left, Right or Top without perspective, or from an angle (Iso). **Flat** switches the perspective off in any view. One finger does what **Orbit**, **Pan** or **Image** says, and two fingers pinch to zoom. The **handles** on the picked faces move (arrows), turn (rings) or scale (boxes, the middle box scales all axes) them by a drag; **Snap** uses the Step row, the Turn degrees and 10 %, and one drag is one undo step. **Pick picture** opens a drawing to trace in the flat views; each view keeps its own place and size, 25 to 100 % sets how strong it is, and it is not saved with the mesh.
- **Inset and Edge lines (12.2.0 beta 34).** **Inset** puts a smaller copy inside every picked face, as far from the edge as the Step row says, joined to the old edge by a ring of slanted faces. **Raised** pushes the copy out by half a step, **Sunk** pulls it in, **Flat** leaves it level, and the copies are picked afterwards. **Edge lines** draws a light line on every edge where two faces meet at more than 35 degrees; it shows in the editor only. The `mesh_edit` tool has the matching `inset` step.
- **Lit (12.2.0 beta 34).** **Lit** shows the model the way the game draws it. The mesh is written as the same `.glb` that Save writes, read back by the engine's own model loader and drawn by the engine's scene renderer with a sun, a weak fill light and ambient light. The picture lies under the editor's lines, handles and picked faces, and it is made on a thread of its own, so the editor stays smooth; the flat faces show until it is ready or when Lit is off. **Sun** keeps the light where it is in the world, so a face has the same shade from every view; **Camera light** lights from the side of the eye. In beta 34 it was the engine's CPU renderer; from beta 35 the GPU draws it (see below), and the CPU picture is the fallback. The `mesh_view` tool has the matching `mode` `lit` and `light`.
- **GPU view, points, edges, bevel, baked shadow and clips (12.2.0 beta 35).** The lit view is drawn by the GL scene renderer on a thread of its own (a transparent texture view under the editor's lines and handles), with the sun, a fill light, ambient light and the sun's real shadow. **GPU view** switches it off, **Shadow** switches the shadow off; if the GPU view cannot start or draws nothing in five seconds the editor says why and shows the CPU picture. **A tap picks Faces, Points or Edges** (an edge is two points next to each other in a face): points and edges move by the Step, **Weld** joins points into one, **Delete faces** removes the faces that use the picked points, **Pick sharp** and **Pick outline** pick edges. **Bevel edges** cuts picked edges into a slanted strip as wide as the Step row; **Sharp edges** and **Outline** under Bevel do it for the sharp edges of the picked faces or their outline. An edge can be bevelled when exactly two faces share it and both of its ends meet exactly three faces; others are left and counted. **Bake shadow** darkens corners and gaps in the face colours (0.5, 1 or 1.5; picked faces or all) and is part of the saved model; Undo takes it back. The **Animate** tab makes **clips**: a length, a loop flag and, for each part, keys (a time and a pose: move, turn round the pivot in degrees, scale). Between keys the numbers slide in a straight line, a part holds its first and last pose, and a part on a parent follows it. **Play** runs a clip at 0.5x, 1x or 2x and the view shows its pose. Clips are saved in the `.mesh.json` file (`clips`); from beta 36 they are also in the `.glb`, so a game can play them. Keys are not part of Undo.
- **Clips in the `.glb`, `mesh_read` and `mesh_render` (12.2.0 beta 36).** When a model has clips, **Save** writes the `.glb` as a rigged file: one joint per part, the pivots kept, each clip a glTF animation named like the clip. A game plays it like any skinned model, for example `anim = { clip = "walk" }` or a state machine whose states name the clips. A model with no clip is written as before. `mesh_read` answers with numbers (size, every part's box, pivot and parent, checks for floating, buried or inside-out parts and left against right, what each part covers of the front, right and top views, letter pictures); `mesh_render` answers with a lit PNG and the same numbers. Both are read-only.
- **Modifiers, camo, Knife, Bridge, Merge and handles on points (12.2.0 beta 38).** The **Model** tab has a **Modifiers** list for the chosen part: **Mirror** (about the plane at 0 of the Axis row), **Array** (the count and the Step), **Solidify** (a second skin inside, as thick as the Step), **Subdivide** (every face cut in four), **Smooth** and **Smooth 2** (the same, then the points move toward the middle of their faces, so a box rounds off) and **Camo** (woodland, desert or winter, over the whole part; the size row says how many units one tile of the picture covers, **New pattern** changes the blobs). A part holds up to 6 modifiers and one camo; the order counts (Mirror then Array copies the mirrored part too). The mesh file keeps the plain faces and the list (`mods` on the part), so a modifier can be taken off with **Remove last** or **Clear**. The Lit view, the saved `.glb` (plain and rigged) and `mesh_read`, `mesh_render`, `mesh_view` show the result; **Apply this part** and **Apply all** turn it into real faces (the faces are numbered again). A camo part gets UV coordinates from the way each face looks (top and bottom use x and z) and the picture is a 64 by 64 PNG inside the `.glb`; the modifiers may make up to 60000 faces. **Knife (2 points)** cuts the face that has both points as corners, not next to each other; **Knife (2 edges)** cuts between the middles of two edges of one face, and the faces on the other side get the new point so no gap opens. **Bridge** (two picked faces with the same number of corners) joins them by a ring of four-sided faces and removes the two faces. **Merge** joins the picked points, or every point when none is picked, that are closer than 0.01, 0.05, 0.1 or 0.25 units: Mirror and Array leave doubled points where copies touch. With **Pick: Points** the Move, Turn and Scale handles work on the picked points. The Animate tab also has easing for each key (linear, smooth, in, out or step; the `.glb` plays the same), **Copy pose**, **Paste** and **Paste mirrored**, and the Model tab has **Loop cut** (pick one edge; the strip of four-sided faces that it crosses is cut). Log: `mesh: ...` lines say what a tool did. MCP: `mesh_edit` steps `modifier { type: mirror|array|solidify|subdivide|camo, part, axis, at, count, offset, thickness, levels, smooth, colors or preset, size, seed }`, `remove_modifier { part, index }`, `clear_modifiers { part }`, `apply_modifiers { part }`, `knife { points } or { edges, ratio }`, `bridge { faces }` and `merge { points, distance }`. Tested: not compiled or run by the author; `MeshModsTest` (started by hand from the Actions tab, Test mesh editor) checks the face counts of every modifier, the mesh file round trip, the camo `.glb`, knife, bridge and merge.
- **UV unwrap, texture painting and bones (12.2.0 beta 39).** The **Paint** tab has **Unwrap**: the faces (as the `.glb` has them, with the modifiers applied) are cut into islands of neighbours that face about the same way and belong to the same part, each island is flattened along the normal of its first face, all islands are packed into a square picture of 128, 256 or 512 pixels at one scale, and the colours the faces have now are painted into it, so the model looks as before. A part with a camo modifier keeps its camo and is not painted. **Finger paints** lets one finger paint the model with a round brush (radius 1, 2, 4, 8 or 16 picture pixels, the palette colour; a second finger stops the stroke); **Finger turns view** gives the finger back to the camera. The **Picture panel** in the corner of the view shows the picture with the layout lines and can be painted on as well. **Fill picked faces** fills the picked faces in the picture and **Undo stroke** takes back the last 12 strokes (painting is not part of the Undo above). The picture is saved as `models/<name>.paint.png`, the layout in the mesh file (`uv`, a version 3 file), and the `.glb` carries the picture as the base colour picture. The layout belongs to the faces as they were unwrapped: move, turn, scale and the handles keep it and the picture stretches with the faces; a step that adds, cuts or deletes faces makes the `.glb` leave the picture out and the editor says to unwrap again (the painting is lost). The GPU view shows the picture; the CPU Lit view and the flat views show the face colours. The **Bones** tab makes bones: **+ Bone** puts one at the middle of the picked faces (or at the origin) pointing up, the Step buttons move the head, the tail or both, **Head to picked** and **Tail to picked** place an end, **Sits on** sets the parent bone (a bone turns round its head and carries the bones that sit on it), and a mesh holds up to 32 bones. With bones the `.glb` is a skin whose joints are the bones: every point follows up to four bones, the nearest the most, from the distance to the line between the head and the tail; **Smooth** (0, 0.3, 0.6 or 1) says how far a bone's pull reaches over the next one (0 is hard). **Bind** makes every point of a part follow one bone alone (a turret, a wheel) and **Let go** frees it. The Animate tab then has a chip for each bone and keys the bone the way it keys a part (a track called `bone:` and the name); with bones only the bone tracks are written to the `.glb`, the keys of parts are not, and the view shows the pose through the same weights. Bones are not part of Undo. MCP: `mesh_edit` steps `unwrap { size }`, `tex_fill { color, part or faces }`, `tex_dab { color, at, to, radius }`, `tex_remove`, `bone { name, head, tail, parent }`, `delete_bone { name }`, `bind { part, bone }` and `smooth_bones { value }`, and `key`, `delete_key`, `clear_track` and `copy_pose` take `bone` (and `to_bone`) in place of `part`; `mesh_info` lists the picture and the bones, and `mesh_view`, `mesh_read` and `mesh_render` pose a clip through the bones. Tested: not compiled or run by the author; `MeshTexRigTest` (started by hand from the Actions tab, Test mesh editor) checks that every corner gets a place inside the picture, that the face colours are in it, that the layout fits again after points move and not after faces are added, the PNG round trip, the mesh file round trip of the picture and the bones, the weights (they add up to 1, hard weights follow the nearest bone, a bound part follows one bone), the rest pose and a turned bone, the `.glb` with the picture and with the skin and a bone clip, and the `mesh_edit` steps.
- **Cylinder sides and bigger meshes (12.2.0 beta 40).** Model editor: cylinder sides. Choose 8, 12, 16, 24, 32, 48 or 64 sides (8 stays the default). Model editor: bigger meshes. The limit goes from 10,000 faces to 20,000 (about 40,000 triangles of four-sided faces). Project files are still limited to 4 MB, so a painted or camo model reaches that sooner. Model editor: big meshes. Above 4,000 faces there are no edge lines and, over the lit picture, only picked faces are outlined; above 5,000 faces undo keeps 15 steps. MCP: `mesh_edit` `add` takes `sides` (3 to 64) for a cylinder. Model check: a warning above 140,000 triangles.
- **Fewer triangles (12.2.0 beta 42).** The **Modifiers** list of the **Model** tab has **Decimate 75%**, **Decimate 50%** and **Decimate 25%**. Every face of the part is cut into triangles and about that share of them stays. The triangles are reduced for each colour on its own and the border of each colour (and of the part) does not move, so no gap opens between colours. No point moves and none is made. A round shape may keep more than the share, because the reduction stops before it bends the shape by more than a tenth of its size. Like the other modifiers it stays on the part, the Lit view and the `.glb` show the result, and **Apply this part** makes it real; the result is triangles, and the layout of an earlier unwrap no longer fits, so unwrap again. MCP: `mesh_edit` step `modifier` with `type` `decimate` and `ratio` (0.05 to 0.95, default 0.5). The reduction is done by meshoptimizer (MIT).
- **Cut and join (12.2.0 beta 43).** The **Parts** tools of the **Model** tab have **Subtract**, **Join** and **Intersect**. They work on the chosen part and the part picked under **With**. To cut a window: add a box where the window goes, press **New part**, choose the wall part, set **With** to the new part and press **Subtract**. Both parts must be closed shapes. Their modifiers are applied first. The result is triangles with the old colours, all in the chosen part, and the second part is left empty. Unwrap again after it. MCP: `mesh_edit` step `boolean`. The work is done by Manifold (Apache-2.0).
- **MCP.** `mesh_info` reads the meshes. `mesh_view` (beta 33) draws a text picture of one from the front, back, left, right, top or iso, and with `mode` `lit` (beta 34) with the engine's own lights, and (beta 35) with `clip` and `time` in the pose of a clip. `mesh_info` (beta 35) lists the clips and, with `points: true`, the numbered points. `mesh_edit` builds or changes one with a list of steps (add a shape of a size at a place, select, move, scale, rotate, mirror, array, extrude, inset, paint, delete, part, and from beta 35 bevel, shadow, move_points, weld, delete_points, clip, key, delete_key, clear_track, delete_clip) and saves the `.glb` beside it; it needs the Write switch and the assets permission.
- **Log.** Lines that start with `mesh:`.

**Slow-shader warnings.** The text check warns about `highp`, `discard`, loops, noise calls, two or more sin/cos/pow-type calls and two or more `texture2D` calls. They show in the shader editor, in `check_shader` and in the Log tab. They count words in the text and are not measurements.

**Tested.** Nothing was compiled, no unit test was run and nothing was tried on a phone.


## Frame budget and plugin.json over MCP (12.2.0 beta 21)

**Frame budget.** The resolution governor and the quality tier governor compare the cost of a frame with a budget. Before beta 21 the budget was always 60 fps (16.7 ms). Now it is the fps of the layer (`fps`, 30 when the plugin sets none), or less when the heat limit or the tier's frame-rate ceiling asks for less. A plugin with `fps = 60` keeps the 16.7 ms budget. The layer is still drawn at up to 60 fps, so a game that is cheap enough still runs at 60.

- **What it changes.** A game that runs steadily at 30 to 40 fps is no longer stepped down in resolution for missing 60.
- **What it does not change.** The tier ceilings (Low: 70% resolution and 30 fps), a layer with `autoQuality: false` (not governed at all), and the shadow level of 3D scenes (it still judges frames against 60 fps).

**plugin.json over MCP.** `write_file` and `replace_in_file` can change `plugin.json` of a project of yours. They need the Write switch, as before.

- The `id` must stay the same.
- MCP cannot add a permission. It can take one out. Permissions are allowed in the Studio.
- A manifest the app would refuse is not saved, and the answer says why. Nothing is changed in that case.
- The old manifest is kept for the `undo` tool. The plugin is reloaded the way any other saved change reloads it.
- The other write tools (`set_controls`, `edit_object`, `add_object`) still refuse `plugin.json`. The tool texts did not change, so `docs/MCP.md` did not change.

**Tested.** Nothing was compiled as an Android app, no unit test was run and nothing was tried on a phone. No new unit test.

## Sound Lab (12.2.0 beta 22)

Open it with **Sound** on the Studio toolbar. Sounds are saved as 16-bit mono WAV in `sounds/`; play one with `kb.playAudio("sounds/name.wav")`. A sound made with the sliders also keeps `name.sfx.json`, so it can be opened and changed again. Editing the wave drops that recipe. Imports are cut to 40 seconds and mixed to mono. Speed changes pitch and length together. MCP: `sound_info`, `make_sfx`, `edit_sound` (see MCP.md).

### Custom waves (12.2.0 beta 23)

**Draw wave** (next to SFX maker and Edit wave) is a pad for one cycle of a wave. Draw with a finger; the sound is made again when you lift it. Sine, Square, Saw, Triangle and Pulse put a basic wave on the pad, Random builds one from sine harmonics, Smooth softens it and Flip turns it upside down. The wave repeats at **Pitch** (0 is about 60 Hz, 1 about 1900 Hz) and **Sweep** slides the pitch two octaves down (-1) or up (1) over the length. Noise, Punch, Decay and Length work as in the presets. The wave is centred and scaled when it is played, so a drawn wave never thumps.

A custom sound saves as `sounds/name.wav` plus `sounds/name.sfx.json` with `"type": "custom"`, `sweep` and `wave` (4 to 512 numbers from -1 to 1). Opening it in the Sound Lab goes straight to the pad. MCP: `make_sfx` with `type: "custom"` and one of `wave`, `harmonics` or `shape` (see MCP.md).

### Safer sounds, remix and file tools (12.2.0 beta 27)

An AI cannot hear, so the Sound Lab now stops the worst mistakes by itself. Noise is capped at 0.7 (0.9 for a whoosh) and its filter at 2400 Hz, so a sound can no longer become the static of a TV with no signal. Two new presets, **Powerup** (four rising steps) and **Whoosh** (filtered noise that swells and fades), are buttons in the SFX maker and types of `make_sfx`. A custom `wave` sent by an AI is smoothed first and refused when it crosses zero more than 40 times in a cycle. The `sound_info` report also warns about harsh and hissy sounds, not only plain noise.

**Remix.** Put ready-made WAV files in the project's `sounds/` folder (an AI sends them with `import_sound`, or import them in the Sound Lab, which uses the phone's decoder for MP3, OGG and M4A). `remix_sound` takes one of them, changes its pitch (0.5 to 2) and volume (0 to 2), can lay a second sound over it (`layer`, with `layer_pitch`, `layer_volume` and `layer_delay`) and saves a new file, `name_remix1.wav` unless `out` is given. The sources are not changed and the result is cut to a peak of 0.95, so it cannot clip.

**Import sound.** `import_sound` takes up to 6 16-bit WAV files as base64 text, about 700 KB in one call, because the request body is limited to 1 MB. Each is saved as `sounds/<name>.wav` (or in `folder`): letters, digits, `_`, `.` and `-` only, so a name cannot leave the project; stereo becomes mono and a rate above 44.1 kHz is lowered to it. A sound longer than 40 s, or over 2 MB as a 16-bit mono WAV, is refused, and so is anything that is not 16-bit PCM WAV (MP3, OGG and M4A go in with Import in the Sound Lab). When one file of a call is refused nothing is saved. A name that is already there is replaced only with `replace: true`, and its `.sfx.json` recipe is dropped. `loop: true` fades the first and last 10 ms and the answer gives the loop length. Only import sounds you have the right to use.

**Files.** `move_file` renames a file or moves it to another folder (the ending and the kind of file stay the same, and the `.sfx.json` recipe goes with its `.wav`). `delete_file` deletes one. plugin.json and the main script are refused. Both need the Write switch, respect `lock_file`, answer with the files that still mention the old path, and `undo` brings the project back. For team slots they need the permission of the file; sounds, pictures and models (`.wav`, `.ogg`, `.mp3`, `.m4a`, `.png`, `.jpg`, `.jpeg`, `.webp`, `.glb`, `.bin`) count as **assets**.


## AI team (12.2.0 beta 25)

Two or more AI assistants can work on one project without overwriting each other. On the **AI (MCP)** page you make up to 4 slots (A to D). A slot has its own link and token, so the phone knows who is calling; a name an AI sends about itself is not trusted. Two or three slots work as well as four, and the main link keeps full access.

- **Accept.** The first call on a slot is a request. You tap Accept or Reject on the page. Reject kills the token.
- **Permissions.** Four switches per slot: **scripts** (`.lua`, `.js`, `plugin.json`, `set_controls`, `write_mod`, `edit_mod`), **scenes** (other text files, `edit_object`, `add_object`, texture and shader on an object or a material slot), **assets** (`.frag`, `.vert`, `.glsl`, `.mesh.json`, `.sfx.json`, `import_model`, `mesh_edit`, `make_texture`, `generate_texture`, `stamp_texture`, `write_shader_graph`, `make_sfx`, `edit_sound`, `remix_sound`, `import_sound`, and `move_file` and `delete_file` on sounds, pictures and models) and **play** (`play_project`, `stop_project`, `set_enabled`, `undo`, `run_mod`, `restore_mod`). A permission belongs to one slot at a time; turning it on for a second slot asks whether to take it from the first. Reading is open to every slot. A slot sees only the tools its permissions allow, and a call it may not make answers `E_DENIED` with the letter of the slot that holds the permission.
- **Board.** The AIs do not talk to each other; they talk to the phone. `team_board` shows slots, tasks and new notes. `post_note` and `read_notes` pass short notes. `add_task`, `claim_task` and `set_task` keep two AIs off the same job: the first call that reaches the phone gets it, the other is told who has it, and a claim with no update for 10 minutes can be taken over. The phone never pushes anything into an AI app: you tell each AI to check the board.
- **Other controls.** Pause a slot, make a new token for it, remove it, copy its link (and its public link when the relay is on). The page shows tasks and the newest notes and has a note box for you.
- **Saved.** Slots and permissions are kept in the device-only `pocketlight_mcp` preferences, like the token. Notes and tasks stay in memory only.
- **MCP.** `team_board`, `post_note`, `read_notes`, `add_task`, `claim_task`, `set_task` (read-only in the sense of the Write switch: they change only the board). New error code `E_DENIED`. See `docs/MCP.md`.
- **Log.** Every slot action on the page (added, accepted, rejected, removed, permission on, off or taken, paused, resumed, new token) is one line in the MCP console, never with a token.
- **Tested.** Nothing was compiled as an Android app, no unit test was run and nothing was tried on a phone. `McpTeamTest` is written (slots, permissions, the board and the dispatcher for a slot); the build on GitHub runs it with `McpDocsTest`, which checks `docs/MCP.md` against the tool list. Not checked: that the public relay accepts the slot tokens (they have the same shape as the main token, but the relay worker is not in this repo).

### Stale claims, Release and Reassign (12.2.0 beta 26)

An AI can run out of usage in the middle of a job, and the phone cannot know: it only sees that the AI stopped calling. Beta 26 makes that visible and gives you a way out.

- **Last seen.** Every slot shows when it last called. An accepted slot that is silent for longer than the stale time turns red.
- **Stale time.** A job that is being worked on and has had no update for the stale time is marked STALE and any other AI can take it over with `claim_task`. You pick 5, 10, 20 or 30 minutes on the page (default 10); it is saved with the slots.
- **Release and Reassign.** Buttons on each job on the page. Release frees the job. Reassign gives it to a slot (the job is then assigned to that slot and cannot be claimed by another). The AI that had the job and the AI that gets it each receive a note.
- **MCP.** No new tool. `team_board` now shows "seen ... ago" for each slot and marks a stale job. The text of `claim_task` says the stale time can be changed (docs/MCP.md changed with it). Habit for the AIs: call `set_task` with `doing` and a note after each step ("walls done, doors left"); it refreshes the timer and tells a successor where to continue.
- **Log.** Stale time, Release and Reassign write a line to the MCP console, like the other slot actions.
- **Tested.** Nothing was compiled as an Android app, no unit test was run and nothing was tried on a phone. New tests are in `McpTeamTest`.

### Background play, read_docs and the rendering wiki (12.2.0 beta 28)

- **Background play.** With the switch **Play in the background** on the MCP page (off by default) and no Studio open, `play_project` runs the project with no screen: the phone sends the frame events itself. This changes the beta 78 rule that the Studio has to be open. The 30 s limit, the Write switch and `stop_project` work as before. Nothing is drawn, and the project must be on.
- **`read_docs`.** Serves `PLUGINS.md`, `docs/RENDERING.md` and `docs/POCKETLIGHT.md` from `app/src/main/assets/docs/`. The copies must equal the originals (`McpManualsTest`): after editing one, copy it there.
- **Tested.** Nothing was compiled, no unit test was run and nothing was tried on a phone.


### Flight recorder and bottleneck finder (12.2.0 beta 30)

- **Why.** An AI that plays over MCP cannot see the screen, and the old "3D frames" line of the diagnostic report skipped the frame after every idle pass and the first 30 seconds of each open. A game whose script updates the scene at 30 Hz while the GL loop runs at 60 Hz showed almost no frames. Nobody could tell whether it lagged or where the time went.
- **The recorder (`PerfRecorder`).** Every frame a 3D layer draws is recorded, with no switch and nothing skipped: the gap to the frame before, the draw time on the GL thread, the scene draw (collect, sort and group, the rest), the scene snapshot, the buffer swap, draw calls, GL calls, objects, resolution, heat, tier and how many idle passes the loop made waiting for the script. Each layer keeps totals, a histogram, one row per second for the last 300 seconds (with heap and garbage collection) and the 24 worst frames, each with a cause.
- **Idle gaps.** A gap of 100 ms or more after idle passes is a still scene with nothing to draw. It is counted apart (`still-scene waits` in the 3D frames line, `idle gaps` in the verdict) and never as a slow frame.
- **The verdict.** Plain rules over those numbers name the bottleneck: GPU (the swap waits), CPU scene preparation, draw calls, the GL thread outside the scene draw, the script (the loop found nothing new to draw), or a steady frame cap. It also flags spikes, a lowered resolution and heat. A draw over 16.7 ms misses one display refresh, so it is called out as the reason for a 33 ms frame time.
- **MCP.** Three tools, all read-only and open to every slot: `read_perf` (views `verdict`, `layers`, `worst`, `timeline`, `all` and `report`, the whole diagnostic report in parts), `perf_objects` (`start`, `read`, `stop` for the cost of each object) and `mark_perf` (a note on the timeline, and `reset` to start a clean run). `play_project` and `stop_project` write a mark themselves. The first lines of the server instructions tell an AI to call `read_perf` when a game may be slow.
- **Report.** The diagnostic report has a new "Bottleneck finder" block: verdict, where the time went, the worst frames and the last 20 seconds.
- **Log.** The recorder writes nothing to the console; its numbers are read with `read_perf`.
- **Tested.** Nothing was compiled as an Android app, no unit test was run and nothing was tried on a phone. New tests are in `PerfRecorderTest`.

### Tick recorder (12.2.0 beta 31)

- **Why.** Beta 30 could say that a game's scene reached the GL thread only 15 times a second and that "the script" was the bottleneck, but not how often the script ran, what a run cost, or why it was so rare. The beta 30 report of Block Front showed a new scene every 66 ms, which is exactly one step of the script ticker.
- **The ticker.** `ScriptFrameTicker` (Overlay.kt) is what calls the scripts' `frame` event. It chooses a step from the smoothed cost of a tick: 15 ms (60 a second) up to 6 ms, 32 ms (30 a second) above 6 ms, 66 ms (15 a second) above 14 ms. After a tick over 8 ms it also rests for twice the tick's length. So a game whose tick costs more than 14 ms is held to 15 scene updates a second by the ticker, whatever the GL thread could do. Beta 31 only measures this; it changes no step.
- **The recorder (`PerfTicks`).** Always on, no switch. For every tick it writes the time since the tick before, the step the ticker chose, the tick's cost, how much of the cost was the `kb.scene` call (the rest is the script: its simulation, the Lua that builds the objects table and every other host call) and whether a rest held the tick back. For every `kb.scene` call, inside a tick or not, it writes the time, the objects the patch carried and how many of them were new. Once a second it reads ART's allocation counter (`art.gc.bytes-allocated`, the whole app, all threads), so the allocation per second and per tick can be read; a phone that does not give the counter shows "not measured".
- **The verdict.** The tick lines end the `read_perf` verdict and the "Script ticks" block of the diagnostic report. A tick rate under 27 a second with the ticker on its slowest step for half the ticks is named as the ticker's own throttle, with the smoothed cost that caused it.
- **MCP.** `read_perf` has a new view, `ticks`: the same lines plus one row per second (ticks, cost, kb.scene calls and time, objects per call, step, allocation). It works before the first 3D frame. `mark_perf` with `reset` empties the tick recorder too.
- **All layers.** With two layers or more, the verdict adds what they cost together and names a layer that draws no objects but keeps its thread busy 10% of the time or more. Each layer draws on its own `mod-gl` thread; the threads share the GPU and the CPU cores.
- **Fixed: the screen label.** The layers block said "not on the game screen" for a layer whenever its last frame was drawn off the game screen, so a report shared after closing the game was wrong. It now says where most of the frames were drawn.
- **Objects sent as a list.** `objects = { {id=..., model=...}, ... }` (a list) replaces every object of the scene. Before beta 31 each entry made a new object; now an id the list names again is read into its old object, set back to the defaults first, so what is drawn is the same. `objects = { id = {...} }` (a map) patches objects in place and was never affected. The tick lines count an object read again as not new.
- **Tested.** Nothing was compiled as an Android app, no unit test was run and nothing was tried on a phone. New tests are in `SceneRecycleTest`, `PerfTicksTest` and `PerfRecorderTest`.

### Plugin memory budget (12.2.0 beta 60)

- **No fixed limits.** The 256 and 4096 objects, 1024 models, 4096 files and 64 instanced groups are gone. What a plugin may hold depends on the phone's memory, like in Unity.
- **The budget.** An eighth of the phone's RAM per plugin, at least 128 MB and at most 1 GB (384 MB for a 32-bit app); 256 MB when the phone's memory is not known. It shrinks while Android has little free memory, but never below what the plugin already holds and never below 64 MB, so another app cannot stop a small plugin.
- **What is counted, per plugin.** Scene objects (an estimate per object), models on the GPU (the real size of their buffers), pictures on the GPU (width times height times 4) and the Lua heap (the VM's own count, QuickJS plugins excluded). The numbers are a floor, not the whole use.
- **The stop.** A plugin that reaches 95% of its budget is stopped on the spot: no more events, timers or drawing, its scene stops loading and drawing, and it is switched off until it is turned on again on the Plugins page, so it cannot start and run out of memory in a loop. The keyboard and the other plugins keep running. This is the same idea as the keyboard's safe mode.
- **The notice.** A see-through screen opens on top of whatever is on screen with the text "Out of memory click for more details or contact the developer of this plugin". Tapping the card shows the details: the plugin, the percent, the memory by kind, the number of scene objects and the last change that tipped it over, with a button to copy the text.
- **For plugin makers.** From 80% `read_perf` says "close to the limit". Send fewer objects, reuse models and use smaller pictures.
- **MCP and the report.** Every `read_perf` answer starts with a memory line, the `report` view and the diagnostic report have a Plugin memory block, and a stop is logged in the plugin's log.

### Material sorting and the material buffer (12.2.0 beta 60)

- **Sorting.** Solid surfaces are drawn grouped by material (shader file, picture, model part, then unlit, double sided, alpha cut, reflection) and near to far inside one material. On a tile-based GPU such as the PowerVR of the Redmi 9C the hidden pixels are skipped by the GPU, so fewer state changes are worth more than near-to-far order.
- **The material buffer.** On OpenGL ES 3.0 the picture-yes-or-no, unlit, alpha-cut and reflection numbers of every instanced group go into one uniform buffer, written once a frame as a new buffer so the GPU never waits for the last frame, and each group binds its own record. Groups that follow each other with the same numbers share one record.
- **Fallbacks.** If the phone refuses the block, or the first frames give a GL error, the plain uniforms are used from then on and the report says so.
- **Always on (12.2.0 beta 63).** The two Diagnostics switches, "Sort 3D objects by material" and "Material buffer for instanced groups", are gone: both are the way PocketLight draws now. The material buffer still falls back to plain uniforms on a phone that refuses it.

## Voice Acting (12.2.0 beta 65)

The AI is the director and you are the voice actor. The AI sends a line (the words and a delivery note, for example "Help" and "Panicked and hopeless. Barely a whisper. Out of breath."), you say it in your own voice, and the take you keep becomes a sound in the game. Nothing is generated and nothing is cloned: the phone only records what you say.

**On the phone.** Open a project in the Studio and tap **Voice** on the toolbar, next to Sound. A red number on the button is how many lines wait for you. The panel is landscape and shows one line at a time:

- **The line.** The words, the director's note and "LINE 2 OF 6". **Skip line** leaves it out.
- **Record.** Hold the red button and speak, let go to stop. A quick tap starts a take and a second tap ends it. A live wave and a timer show while it records. **Cancel take** throws it away. A take is cut at 20 seconds and a take under 0.3 seconds is refused as too short. The first time, Android asks for the microphone.
- **Review.** Play the take back. The panel shows its length, its peak in dB and a loudness word: Silent, Clipping, Very quiet, Quiet or Good. These are measured, not heard: the panel cannot tell panic from calm. **Retake** records the line again and **Keep** saves it.
- **Keep.** The take is saved as `sounds/voice/<name>.wav` (16-bit mono WAV, at most 44.1 kHz) in the project and the project is saved, so `kb.playAudio("sounds/voice/help.wav")` and the Sound Lab see it at once. Saving reloads the plugin like Save & Run, and the earlier version stays in Versions. Until Keep, a take is only in memory.

**MCP.** `voice_line` sends one line, or up to 12 with `lines`, each with `text`, `note` and an optional file `name` (made from the text when left out; a name that is already a file is refused unless `replace` is true). `voice_status` lists the lines with their state (waiting, recorded not kept, kept with its file, skipped) and measures every take; with `wait_seconds` (1 to 20) and `since` (the `state:` code of the last answer) it waits until the user records or keeps something, so the AI hears about it without polling. `voice_feedback` puts a short note from the director under the take that waits for review, and with `retake: true` the panel suggests Retake. `voice_clear` empties the panel; files already kept stay. None of these needs the Write switch, because the user decides on every take. For a team slot, `voice_status` is open and the other three need the **assets** permission. The AI cannot hear a take: it judges length and level from the numbers and then measures the file with `sound_info`. The full text is in docs/MCP.md.

**Limits.** Lines are held in memory for the app session (60 per project; finished ones go first), a take is at most 20 s (1.7 MB), and the microphone must be free: voice typing or a plugin that listens with `kb.audio` can hold it.

## Toon and PBR-lite shaders (12.2.0 beta 75)

A shader file (see Material shaders) may now define two more functions. Each is optional and the file needs at least one of the three. Nothing changes for a file that only has `shade`.

- `vec3 shadeLight(vec3 base, vec3 normal, vec3 view, vec3 light, vec3 lightColor, float atten)` is called once for every light instead of the built-in diffuse and highlight. Give back the whole colour that light adds (the surface colour included): `base` is the colour of the surface (colour times picture, after `shade`), `normal`, `view` and `light` are unit vectors, `lightColor` is the light's colour and `atten` is its fall-off with the sun shadow already in it. The ambient light and the sum of the lights stay the engine's.
- `vec3 shadeFinish(vec3 base, vec3 lit, vec3 normal, vec3 view, float time)` is called once after all lights, for a lit object, before `reflect` / `mirror`, the emission and the fog. `lit` is the colour so far; give back the new one.
- The uniforms of the built-in shader are in the file's reach, for example `uSky` and `uGround` (the gradient colours of the scene).
- **Examples:** `docs/shaders/toon.frag` (3 light bands, hard highlight, rim light, fake outline) and `docs/shaders/pbr_lite.frag` (metallic, roughness, GGX highlight, Fresnel, an environment). The MCP tool `write_starter_shader` writes either into a project as a new file. In `pbr_lite.frag` change `kMetallic` and `kRoughness` at the top (0 to 1); one file is one material. Name a file in a material: `"material": { "shader": "shaders/toon.frag" }`.
- **Normal map.** Put `"normalMap": "textures/brick_n.png"` in a material (an object's, a slot's, or a `kb.scene` patch) and the line `// kb: normalmap` in the shader file. The engine then bends the normal with the picture before any light is added, so `shade` is not affected, and `shadeLight` and `shadeFinish` get the bent normal. The picture is OpenGL style (green up); if the bumps look hollow, flip the green channel. There are no tangents in the models: the engine builds the frame from the screen derivatives (`GL_OES_standard_derivatives`). On a phone without that extension the map is ignored and the compiler gives no error.
- **Environment picture.** Put `"envMap": "textures/sky.png"` in a material and use `kbEnv(vec3 direction, float roughness)` in the file; the engine declares it when the file mentions `kbEnv`, `uEnvMap` or `uEnvCube`. It reads the picture with the roughness as a mip bias, so a rough surface sees a blurred sky. The shape of the picture says what it is: **2:1** is the sky in one picture (the sky at the top, the horizon in the middle). **6:1** is a cube map as a strip of six squares, left to right `+X, -X, +Y, -Y, +Z, -Z`. **4:3** is a cube map as the usual horizontal cross (`+Y` above `+Z`; the row `-X, +Z, +X, -Z`; `-Y` below `+Z`). Any other shape is read as the 2:1 picture. A cube map is uploaded once, each face at most 512 pixels wide and made a power of two, with mip levels. If a cube map looks flipped or mirrored, send the picture and which way it looks wrong: the face directions are written from the usual layouts and have not been looked at on a phone. Without a picture `kbEnv` gives the scene's sky and ground gradient.
- **Units.** The normal map is on texture unit 2, the 2:1 environment picture on unit 3 and the cube map on unit 4 (unit 1 is the colour picture, 7 the shadow map). A material that names a picture but has no shader file that reads it ignores it.
- **Cost:** neither example has a loop. The normal map costs one picture read and a few derivative operations per pixel, `kbEnv` one picture read (a cube map: no `atan` or `asin`, a direction goes straight in). The speed on the Redmi 9C is not measured.
- **Instanced groups.** Solid objects that share a model, a picture, the flags and the same shader file with the same normal map and environment picture are now drawn together in one instanced call, like objects with the built-in shader. The file is built a second time in OpenGL ES 3.00 words (`Scene3dShaders.instFromPlain`); if the phone refuses that version the Log tab says "has no instanced version on this phone" and those objects are drawn one by one, as before. See-through objects with a shader file are still drawn one by one. A group needs at least as many objects as any other group (`InstanceLayout.MIN_GROUP`). The shadow pass already drew grouped objects through the instanced shadow program, so a grouped object with a shader casts its shadow the same way.
- **Studio.** The material list on the left of the shader editor has two more buttons, **Normal map** and **Env map**: tap a slot or an object, tap a button, and choose a picture of the project (or **none**). The change goes into the scene text like the other buttons there.
- **Not built:** a cube map made of six separate files, and the hook in see-through instanced steps.
- **Tested:** nothing was compiled and nothing was run on a phone. The new tests (`ShaderHookTest`, `StarterShadersTest`, `McpShaderToolsTest`, `CubeLayoutTest`) have not run, and `McpDocsTest` has not checked the edited docs/MCP.md. The instanced version of a shader file, the cube map upload and the Studio buttons are the parts with the most risk: they are written but have not been compiled or drawn.

### Live monitor and the Diagnostics tabs (12.2.0 beta 78)

- **Why.** The recorder sees frames. It could not say whether a slow second came from heat, a core running slow, a busy thread or the memory. The monitor reads those, once a second, with the frame numbers beside them.
- **What it reads (`LiveMonitor`).** Total CPU load from `/proc/stat` (when the phone hides it, only this app's load, and the screen says so), the clock of every core against its hardware maximum, Android's thermal status and the battery temperature, a GPU load file where one can be read, the memory of the app (PSS, Java heap, native) and of the phone (free, low-memory line), garbage collections, and the CPU of every thread of the app (`/proc/self/task`). The newest 600 seconds stay in memory. Nothing is written to disk.
- **A number the phone does not give is shown as not readable.** It is never guessed. At its start the monitor tests the files it could read and keeps the answer, which is the "Live monitor probe" block of the diagnostic report and the Monitor probe section of the Reports tab.
- **When it runs.** While a live tab of Diagnostics is open, and for 10 minutes after every `read_perf` with `view` set to `monitor`.
- **Diagnostics tabs.** CPU (load ring, thermal chip, load history, clock per core), GPU (frame rate ring, the GPU name with its OpenGL ES and Vulkan versions, frame time graph, swap wait, draw time, draw calls, objects, GPU load), Memory (game memory, share of the phone, heap graph with garbage collections marked, Java heap, native, free, low-memory line), Threads (busiest threads of the app) and Reports (everything the page held before). The time window is 1, 2, 5 or 10 minutes.
- **MCP.** `read_perf` has a view `monitor`: averages, peaks and clocks for the last `seconds` seconds, the busiest threads, and a one-line-a-second timeline of the last 60 seconds. Read it next to `verdict` to tell a GPU limit from heat or a busy thread.

### Two CPU numbers, clusters and RAM details (12.2.0 beta 79)

- **Why.** The CPU tab showed one number. When Android hid the load of other apps, that number was the load of this app only, and a reader of the report could take it for the whole phone and blame the keyboard for a slowdown that came from something else.
- **Two numbers.** "This app only" comes from `/proc/self/stat`. "Whole phone, all apps" comes from `/proc/stat` where the phone allows it (apps cannot read it since Android 8, and on a Redmi 9C with Android 10 the probe says "no access"). Where it does not, it is an estimate from the idle-time counters of every core (`/sys/devices/system/cpu/cpuN/cpuidle/stateM/time`) when the phone lists them, and nothing at all otherwise. The screen and the report say which of the three it is. `LiveSample.loadPct` is now only the whole phone; the app's number is `appPct`.
- **Clusters.** `MonitorMath.clusters` groups the cores that have the same `cpuinfo_max_freq`. A Helio G35 gives cpu0-3 (2301 MHz) and cpu4-7 (1800 MHz). The CPU tab has a card for each, with the clock now, the clock on average and the load where known.
- **Verdict.** `MonitorMath.verdict` returns one sentence from the app's average load, the whole-phone load (or -1) and the average clock against the top clock. With no whole-phone load it can only say that something else *suggests* itself, and that this cannot be confirmed from inside the app.
- **RAM.** The Memory tab reads `/proc/meminfo` once a second (total, available, free, buffers, cached, swap, active, inactive, shared, slab, app memory, mapped, dirty) and shows decimal GB like DevCheck, so 2772 MiB is 2.91 GB. ZRAM in use is `SwapTotal - SwapFree`. When `/proc/meminfo` cannot be read, only Android's total and available memory are shown and the screen says so.
- **Vulkan.** The version of `android.hardware.vulkan.version` is in `FeatureInfo.version`, not in `reqGlEsVersion` (which is 0 for it, so the report said 0.0). It holds major.minor only; the exact driver version (for example 1.1.100) needs native Vulkan code.
- **Not built:** a whole-phone load through Shizuku or root, the per-core load from `/proc/stat` on phones that allow it, and the exact Vulkan driver version.
- **Tested:** nothing was compiled and nothing was run on a phone. `MonitorMathBeta79Test` has not run. The idle-time estimate is the part with the most risk: it is written for the common cpuidle files and has not been seen working on a Redmi 9C, and the probe lines in the report will say whether this phone lists the counters.

### GPU timer, battery and storage (12.2.0 beta 80)

- **Why.** Android gives an app no GPU load for the whole phone, and `FrameMetrics.GPU_DURATION` starts with Android 12. What an app can ask is the GPU's own clock for the draw calls it sent.
- **`GpuTimer` (one per GL drawing thread).** It uses the OpenGL ES 3 query calls (`glBeginQuery`, `glEndQuery`, `glGetQueryObjectuiv`) with the target `GL_TIME_ELAPSED_EXT` (0x88BF), which a driver that lists `GL_EXT_disjoint_timer_query` accepts. A ring of 4 queries is kept, so a frame never waits for its answer; a result that `GL_GPU_DISJOINT_EXT` marks as disjoint is thrown away. The query starts before the layer draws and stops before `eglSwapBuffers`, so the swap wait is not counted. A GL error from the first query switches the timer off for that layer and the reason goes to `GpuTimes.status`.
- **`GpuTimes`.** The layers publish their average and peak of the last 60 frames twice a second. The monitor adds the averages of the layers that answered in the last 3 seconds (layers draw one after another). The result is in `LiveExtra.gpuAppMs`.
- **Limits.** It times only this app's layers, never other apps. A 32-bit result holds 4.29 seconds, far above a frame. A phone whose driver does not list the extension gets no number and says so.
- **Battery and storage.** `BatteryManager.BATTERY_PROPERTY_CURRENT_NOW` (10000 or more is taken as microamps, else milliamps; `MonitorMath.currentMa`), `EXTRA_VOLTAGE`, `EXTRA_STATUS` and `StatFs` on the files folder (every 10 seconds). All are in `LiveExtra`.
- **Not built:** the exact Vulkan driver version (it needs native code), a GPU timer for layers on OpenGL ES 2, and the timer in Compose drawing (the system draws that, not this app's GL layers).
- **Tested:** nothing was compiled and nothing was run on a phone. `MonitorMathTest.batteryCurrentUnits` has not run. The part with the most risk is the timer: whether the Redmi 9C's PowerVR driver accepts the query target through the ES 3 calls is only known by running it.

### Diagnosis at the top of the report (12.2.0 beta 81)

- The diagnostic report starts with a diagnosis: the findings in order of weight, each with a label (MEASURED, ESTIMATE or INFERRED), the numbers that show it and what to change, then what was checked and is not the problem, what the phone does not let the app see, and one test to run next.
- A slow 3D frame records the CPU time the GL thread itself used. A frame whose wall time is far above it was waiting, not working; the worst-frames list says "starved" for those.
- The Lua profile lists the callers of its top functions with their share of the function's time.
- The script ticker leaves a step only with a margin, and allows 24 ms per tick (instead of 14 ms) while a game runs on its own screen. `PerfTicks.nextStep` holds the rule.
- An automatic backup pauses between files while the keyboard or a game screen is on.

## Texture generator (12.2.0 beta 85)

An AI cannot paint, and until now it could only make a flat colour or a two-colour gradient. Three MCP tools give it real textures, drawn by the app on the phone from a preset and a seed, so the same call always gives the same pictures.

- **`generate_texture`** draws a whole picture set for one material. Presets: `camo`, `panel_seam`, `concrete`, `metal_wear`, `brick`, `wood`, `foliage_alpha` (see-through leaves for cutouts) and `terrain_mask` (a splat mask: red, green and blue are the weights of three ground layers). Pictures are 16 to 1024 pixels on a side, rounded to a power of two, and every one repeats at its edges, so a tiled surface shows no seam (`tile_x` and `tile_y` repeat the pattern 1 to 8 times inside one picture). `palette` takes up to 8 colours, `scale` says how many bricks, planks, panels, leaves or blotches fit across.
- **Maps.** `maps` picks the files: `albedo` (the colour), `normal` (tangent space, OpenGL style, made from the height of the preset, `normal_strength` 0.1 to 10), `roughness` (or gloss with `gloss: true`), `metallic`, `ao`, `emissive` (a glow in the colour you give, where the preset glows) and the packed `orm` (red ao, green roughness, blue metallic) and `rma` (red roughness, green metallic, blue ao). File names add `_n`, `_r` (`_g`), `_m`, `_ao`, `_e`, `_orm`, `_rma` to the name of the albedo.
- **What the engine reads today.** A material reads the colour picture, and through a shader file with the line `// kb: normalmap` the normal map. No material field reads roughness, metallic, ao, emissive, orm or rma yet, so they are made as pictures and are not put on a slot. The answer says so.
- **Material slot in the same call.** With `slot` (and `scene`, default the first scene file) the albedo goes in the `texture` field and the normal map in the `normalMap` field of that slot, and `objects` hands the slot to those objects. For a team slot this needs the **scenes** permission as well as **assets**.
- **Budget.** The answer gives the memory of the set as plain RGBA with mipmaps (a rule of thumb for the Redmi 9C, not a measurement) and warns above 8 MB.
- **`stamp_texture`** draws on a PNG of the project: `rect`, `circle`, `line`, `rivets`, `panel_lines`, `mud` and `text` (a 5 x 7 dot font, 0-9, A-Z, space, - . /), up to 40 stamps in one call. Positions and sizes are fractions of the picture. It writes over the picture or to a new file with `out`.
- **`view_texture`** sends a PNG of the project back as an image, repeated 1 to 4 times across and down, so an AI that can see checks the seams. It needs no Write switch. Only 8-bit PNG pictures (RGB or RGBA, not interlaced, up to 2048 pixels) can be drawn.
- **Safety.** Same rules as `make_texture`: the Write switch, one undo step for the whole call, no replacing a file unless `replace: true`, file names checked.
- **Tests.** `TextureGenTest` (noise joins at the edges, same seed same picture, normal map directions, packing, previews) and `McpTextureGenTest` (the three tools with a fake writer). `McpDocsTest` holds `docs/MCP.md` to the tool list. **Not done yet:** nothing here has been compiled as an Android app, run on GitHub or tried on a phone. Not in this beta: an image-model bridge, and sampling of roughness, metallic, ao and emissive pictures in the engine (a separate change).

## Full Jolt (12.2.0 beta 86)

`kb.physics` reaches the whole of Jolt that is compiled in. Positions are in metres, angles in degrees, +Y is up. A body id is what `addBody`, `addHull` and `addCompound` return.

**Read a body.** `kb.physics.body(world, id)` gives `{ id, kind, motion, shape, mass, pos, rot, velocity, angularVelocity, active, sensor, friction, restitution, halfExtents, linearDamping, angularDamping, gravityFactor }`. `kb.physics.snapshot(world, { moving = true })` gives that for every body (`moving = true` skips static scenery).

**Change a body.** `setFriction`, `setRestitution`, `setLinearDamping`, `setAngularDamping`, `setGravityFactor`, `setMaxSpeed`, `setMaxSpin`, `setSensor(world, id, true)`, `allowSleeping(world, id, false)`, `setAngularVelocity(world, id, { x, y, z })`, `setRotation(world, id, { rx, ry, rz })`, `setMotion(world, id, "static" | "dynamic" | "kinematic")`, `wake(world, id)`, `sleep(world, id)`.

**Push a body.** `addForce(world, id, { x, y, z })` and `addTorque` last for the next step only, so call them every frame. `forceAt(world, id, force, point)` and `impulseAt(world, id, impulse, point)` act at a point of the world, so they also turn the body. `angularImpulse(world, id, { x, y, z })`.

**Contacts and questions.** `contactsDetailed(world)` is the same queue as `contacts` (a contact is given out once) with `{ a, b, point, normal, depth, speed }`. `raycastAll(world, origin, direction, maxDistance, maxHits)` lists every body on a ray, nearest first. `overlapSphere(world, center, radius, maxBodies)` lists the ids that touch a sphere.

**Many poses at once.** `kb.physics.poses(world, ids)` takes a list of body ids and returns one flat list with 7 numbers for every id, in the same order: `x, y, z, rx, ry, rz, found` (`found` is 1, or 0 with zeros before it when there is no such body). One call instead of one `pose` call per body.

**More shapes.** `addHull(world, { points = { x, y, z, ... }, motion, pos, rot, friction, mass })` makes a convex body (4 to 4096 points). `addCompound(world, { boxes = { { pos, size, rot }, ... }, motion, pos, rot, mass })` makes one body from up to 2048 boxes.

**Joints.** `kb.physics.addConstraint(world, { type, a, b, point, axis, limits, ... })` joins body `a` to body `b` (leave `b` out to fix `a` to the world). `type` is `fixed`, `point`, `hinge` (`axis`, `limits = { min, max }` in degrees, `friction`), `slider` (`axis`, `limits` in metres), `distance` (`point`, `point2`, `limits`), `cone` (`angle`) or `swingtwist` (`swing = { normal, plane }`, `twist = { min, max }`). The anchor and the axis are in world space, with the bodies where they stand now. `motor(world, c, speed)` turns a hinge (radians per second) or moves a slider (metres per second); `motor(world, c)` switches it off. `constraintEnable(world, c, false)`, `constraint(world, c)` and `removeConstraint(world, c)`.

**Vehicles.** Make the body with `addBody` (a box with a real mass, for example 1500 for a car or 60000 for a tank), then:

```lua
local car = kb.physics.addVehicle(world, {
  body = chassis, kind = "wheeled",
  wheels = {
    { pos = { -0.8, -0.2,  1.3 }, radius = 0.35, steer = 30, driven = true },
    { pos = {  0.8, -0.2,  1.3 }, radius = 0.35, steer = 30, driven = true },
    { pos = { -0.8, -0.2, -1.3 }, radius = 0.35 },
    { pos = {  0.8, -0.2, -1.3 }, radius = 0.35 },
  },
  engine = { torque = 500, maxRPM = 6000 },
})
kb.physics.driveVehicle(world, car, { forward = 1, steer = 0.3 })
local s = kb.physics.vehicleState(world, car)   -- s.rpm, s.gear, s.speed, s.wheels[i].pos / rot / spin / steer / suspension / contact
```

A wheel takes `pos` (in the body's own space), `radius`, `width`, `suspension = { min, max }` (default 0.3 and 0.5 m), `spring = { hertz, damping }` (default 1.5 and 0.5), `steer` (largest angle in degrees), `brake`, `handbrake`, `driven` and, for a tank, `side = "left" | "right"`. For `kind = "tracked"` each side needs wheels, and `driveVehicle` takes `{ forward, left, right, brake }`: `forward` is the throttle (-1 to 1) and `left` and `right` are the track ratios (1 follows the throttle, -1 runs the other way, 0 counts as 1). To turn on the spot, give `forward` a value and `left = 1`, `right = -1`. The wheel list is in the body's own space; the wheel pictures are moved by the script from `vehicleState`, not by Jolt.

**MCP.** `physics_snapshot`, `physics_contacts`, `physics_query` and `physics_vehicles` read a running game's world (`docs/MCP.md`).

## Material maps (12.2.0 beta 87)

A shader file can read three pictures of its material. Name them in the material (`"normalMap"`, `"ormMap"`, `"emissiveMap"`; `set_material_maps` does it for a slot) and ask for them with a line in the shader file. The engine declares the samplers; do not declare your own (the text check says so).

- `// kb: normalmap` bends the normal with `normalMap` (OpenGL style, green up) before any light is added.
- `// kb: orm` reads `ormMap`: red is ambient occlusion, green is roughness, blue is metallic. `kbAo()` gives the red (1 without a picture). `kbRough(x)` and `kbMetal(x)` give `x` times the green and the blue, so the number in the file stays the base and the picture scales it. The picture is read once per pixel, so calling these in every light costs nothing extra.
- `// kb: emissive` reads `emissiveMap`. `kbEmissive()` gives its colour (black without a picture); add it to the final colour, for example in `shadeFinish`.

The `pbr_lite` starter shader asks for all three. `generate_texture` makes the pictures (`maps: ["orm", "emissive"]`) and with `slot` binds them. Pictures use texture units 5 (orm) and 6 (emissive).

## Fetching a picture (12.2.0 beta 87)

`fetch_texture` downloads one picture from a public https address into the project, for a picture made by an AI picture maker. It refuses private and local addresses, checks every redirect, reads the kind of picture from its bytes and needs `confirm_rights: true`. A picture of this kind is only colour: use it as the albedo and make the other maps with `generate_texture`.

## Quality presets and bloom (12.2.0 beta 93)

- **3D quality presets:** `kb.scene(layer, { quality = "low" | "medium" | "high" })` sets real-time sun shadows (size 512, 1024 or 2048), bloom and the light count (4 on low, up to 8 above). Soft shadow edges and more than 4 lights need the phone's High quality tier
- **Bloom:** new scene option `bloom` (`true`, `false` or `{ level = 1|2, strength, threshold }`). Level 1 is quarter size with one blur, level 2 is half size with three Kawase passes
- Keys named beside `quality` win over it. With `autoQuality` on, bloom is the first thing dropped when frames come late

## MCP tools (12.2.0 beta 109)

Where projects open in the app: a Lua project opens in PocketLight, a QuickJS mod opens in PocketKey. Plugin Studio was removed.

Good order of work: `pocketlight_status`, `list_projects`, `file_outline` or `search_files`, `read_file`, then edit and check with `read_log`. Writing tools need the Write switch.

### File tools

- `move_file`: Renames a file or moves it to another folder of the project: a script, scene, sound, picture, model or any other file.
- `delete_file`: Deletes one file of the project: a script, scene, sound, picture, model or any other file.

### Flicker tools

- `scene_flicker`: Reads the flicker check of the scene the PocketLight Studio shows: how many objects share a surface with another object that looks different (z-fighting, the picture flickers as the camera moves, and both are drawn for nothing), which pairs, where the shared surface is, and which objects are in the most pairs.

### Material tools

- `scene_materials`: Reads a scene file (scenes/<name>.json) and lists its material slots (name, picture, colour, how many objects use each) and the objects that have a picture or a slot.
- `set_object_texture`: Sets the picture (texture) of one object of a scene file: a picture of the project, "" for no picture, or reset to go back to the model's own picture.
- `set_material_slot`: Makes the material slot `name` in a scene file (the `materials` field), or changes it, and can hand it to objects.

### MeshRead tools

- `mesh_read`: Reads an editable mesh (models/<name>.mesh.json) as numbers, for an AI that cannot see pictures: the size, every part with the box round it, its pivot and parent, the checks (parts that float, parts buried in another, parts that look inside out, left against right) and what each part covers of the front, right and top views, then the letter picture of each view.
- `mesh_render`: Draws an editable mesh (models/<name>.mesh.json) lit by the engine's own lights and answers with the picture (a PNG) and with the same numbers as mesh_read, so an AI with eyes sees the model and an AI without eyes still reads it. view is sheet (front, right, top and iso in one picture) or one flat view.

### Mesh tools

- `mesh_info`: Reads the editable meshes of a project (models/<name>.mesh.json, made by the Mesh button of the Studio or by mesh_edit) and reports faces, triangles, points, colours, parts, the size in units, whether the .glb beside it is saved, and warnings.
- `mesh_edit`: Builds or changes an editable mesh (models/<name>.mesh.json) with a list of steps and saves it with the .glb beside it (and the painted picture, when there is one), like Save in the mesh editor: unwrap into a picture and paint it, bones with weights, add a shape of a size at a place, pick faces, move, scale, rotate, mirror, array, extrude, inset, paint, delete, bevel edges, bake shadows, move single points, cut with a knife, bridge faces, merge points, cut or join two parts, put modifiers (mirror, array, solidify, subdivide, decimate, camo) on parts, make parts with pivots and make animation clips with keyframes on the parts.
- `mesh_view`: Draws a text picture of an editable mesh (models/<name>.mesh.json) seen from the front, back, left, right, top or at an angle, so you can check the shape of what you built without seeing the screen.

### Model tools

- `model_info`: Reads the model files of a project (.glb, .gltf, .obj) with the engine's own loader and reports triangles, vertices, parts, materials, bones, clips, pictures, the size in units and warnings for a cheap phone.
- `import_model`: Adds model files to the models/ folder of a project: a .glb, or a .gltf with its .bin and pictures, or a .obj with its .mtl and pictures.

### Motion tools

- `anim_kit`: Explains animation state machines (params, triggers, blend states, layers with bone masks) and shows the machine lines of a project's main.lua.
- `particle_kit`: Explains 3D particle emitters, the caps of each quality tier and what particles cost, and shows the particle lines of a project's main.lua.
- `check_anim`: Runs a machine definition through the engine's own parser and plays it for a few seconds against a list of events, without a phone or a game.
- `check_particles`: Runs emitter definitions through the engine's own parser and simulates them for a few seconds on each quality tier, without a phone or a game.

### Perf tools

- `read_perf`: Reads what the 3D layers recorded while a game ran on the phone: a verdict that names the bottleneck (GPU, scene preparation, draw calls or the script), where the GL thread's time went, the worst frames with a cause each, a timeline with one row per second, how often the game's script ticks and how long a tick takes, or the whole diagnostic report.
- `perf_objects`: Switches the per-object cost measuring on or off and reads it: for each 3D object the milliseconds the renderer spends sending it, its share of the scene, its triangles and draw calls.
- `mark_perf`: Writes a note on the recorder's timeline (for example "started driving") and can empty the recorder first, so the next read_perf holds only the run you are about to make.

### Physics tools

- `physics_snapshot`: Lists the bodies of the running game's physics world: kind, shape, mass, position, rotation, velocity, spin, asleep or active, friction, restitution, damping and size.
- `physics_contacts`: The last contacts that began in the running game's physics world, with the two body ids, the point, the normal, the penetration depth and how fast the bodies approached each other.
- `physics_query`: Asks the running game's physics world: which bodies a ray hits (nearest first, with distance, point and normal), or which bodies touch a sphere.
- `physics_vehicles`: Lists the vehicles (cars and tanks made with kb.physics.addVehicle) and the constraints (hinges, sliders, joints) of the running game's physics world, with each wheel's position, spin, steering, suspension length and whether it touches the ground.

### Play tools

- `play_project`: Presses Play in the Studio for a project and lets it run for up to
- `stop_project`: Presses Stop in the Studio for a run that play_project started, and says what is playing.

### PocketKey tools

- `list_mods`: Lists the QuickJS mods of the user that PocketKey edits: id, name, on or off, size, permissions and how many versions are saved.
- `read_mod`: Reads the installed script of a PocketKey mod.
- `mod_log`: Reads the log of a mod (console.log, kb.log and the errors of the script): the newest lines, or only the errors.
- `mod_versions`: Lists the saved versions of a PocketKey mod (newest first).
- `pocketkey_kit`: A short reference for writing a PocketKey mod: the events, the text and interface calls, and which permission each needs.
- `write_mod`: Replaces the whole script of a PocketKey mod and restarts that mod.
- `edit_mod`: Replaces one exact piece of text that occurs once in a PocketKey mod's script, then restarts the mod.
- `restore_mod`: Puts a saved version of a PocketKey mod back (the current script is kept as a version first) and restarts the mod.
- `run_mod`: Restarts a PocketKey mod with its installed script, waits a moment and answers with the log lines it printed.

### Screen tools

- `game_screenshot`: Gives you eyes on the running game: a picture of the game screen.

### ShaderGraph tools

- `shader_graph`: Reads the node graph that makes a shader file: its nodes and wires, the graph file, and the shader text the graph makes.
- `write_shader_graph`: Saves a node graph and the shader text it makes as two files of a project, in one step.

### Shader tools

- `check_shader`: Checks the text of a shader file of a project (a .frag or .glsl file), or of code you send, without drawing anything.
- `set_object_shader`: Sets the shader of one object of a scene file: a shader file of the project, or an empty string for the built-in shader.
- `shader_status`: Says what the phone's GL compiler did with a shader file of a project the last time a scene drew an object that names it: compiled and linked, or why not, with the lines of the shader file.
- `write_starter_shader`: Writes one of the ready-made shaders (`toon` or `pbr_lite`) as a new shader file of a project.

### Sound tools

- `sound_info`: Lists the sound files of a project, or with path measures one WAV: length, peak, loudness over time and a warning when it sounds like plain noise.
- `make_sfx`: Makes a sound effect with the Sound Lab synth and saves it as a WAV in the project: a preset (jump, laser, hit, explosion, coin, click, powerup, whoosh) or type custom, which plays a wave you define.
- `edit_sound`: Edits one WAV of a project: trim, fade_in, fade_out, reverse, echo, normalize, volume or speed.
- `remix_sound`: Makes a new sound from a WAV that is already in the project: it changes the pitch and the volume and can lay a second WAV over it.
- `import_sound`: Adds ready-made 16-bit WAV sounds to the project's sounds folder, so remix_sound and kb.playAudio can use them.

### Team tools

- `team_board`: Shows the AI team: the slots (letter, name, state, permissions), the tasks and who does them, and how many new notes wait for you.
- `post_note`: Sends a short note (up to 500 characters) to one slot, to all, to `boss` (the user) or to `main` (an AI on the main link).
- `read_notes`: Reads the notes sent to you or to all.
- `add_task`: Adds a job to the team board.
- `claim_task`: Takes a job before you start it.
- `set_task`: Changes the state of a task to todo, doing or done.

### Terrain tools

- `terrain_info`: Reads the terrain files of a project (terrain/<name>.json): size, points, lowest and highest ground, the steepest slope and a small picture of the heights in digits.
- `make_terrain`: Makes a terrain file (terrain/<name>.json): hills, flat, island or valley land with a size, a number of points and a highest point.
- `import_heightmap`: Makes a terrain file from a grey picture of the project (.png, .jpg or .webp): black is the lowest ground and white the highest.
- `edit_terrain`: Changes the heights of a terrain file with brush strokes: raise, lower, smooth or flatten.
- `import_texture`: Adds ready-made pictures (.png, .jpg or .webp) to the project's textures folder, sent as base64.

### TextureGen tools

- `generate_texture`: Draws a seamless picture set for one material from a preset (camo, panel_seam, concrete, metal_wear, brick, wood, foliage_alpha or terrain_mask) and a seed, and puts the PNG files into the project (by default in textures/).
- `stamp_texture`: Draws onto a picture of the project: rect, circle, line, rivets, panel_lines, mud and text, up to 40 stamps in one call, and writes the result over the same picture or to a new file.
- `view_texture`: Sends a picture of the project (a .png) back as an image, repeated 2 x 2 or more if you ask, so an AI with eyes can look at a texture and check its seams.

### TextureMap tools

- `set_material_maps`: Sets the normal, packed ORM, emissive or environment picture of a material slot in a scene file, from pictures that are already in the project.
- `fetch_texture`: Downloads one picture (.png, .jpg or .webp, up to 4 MB) from a public https address into the project's textures folder, so a picture made by an AI picture maker, or taken from a site the user may use, can become a texture.

### Texture tools

- `texture_info`: Reads the pictures of a project (.png, .jpg, .jpeg, .webp) and reports the size in pixels, the memory they take, whether they have transparency and warnings for a cheap phone.
- `make_texture`: Makes a PNG of one flat colour, or a gradient between two colours, and puts it into the project (by default in textures/).

### Project tools

- `pocketlight_status`: Shows the app version, the PocketLight engine number, how many projects there are and what this MCP server can do.
- `list_projects`: Lists every plugin and game project on the phone: id, name, version, engine (lua or js), whether it is built in, whether it is switched on, and how many files it has.
- `list_files`: Lists the files inside one project (a plugin zip): path, kind (manifest, main, text or binary) and size in bytes.
- `read_file`: Reads a text file of a project (a script, a scene file, a map, an entity, a manifest).
- `search_files`: Finds text in the files of one project and lists every match with its file, line number and the line.
- `file_outline`: Lists the functions, the `-- ---------- section ----------` headers and the top-level tables of a Lua or JavaScript file with their line numbers, so you can jump to the right place with read_file (from_line) instead of searching a file of thousands of lines.
- `scene_objects`: Reads a scene file (scenes/<name>.json) the way the Studio opens it, with the linked map and the entities worked out, and lists its objects: id, model, position, rotation, scale, visible.
- `read_log`: Reads the newest lines of a project's script log (what kb.log and the engine wrote while it ran), oldest first.
- `check_syntax`: Compiles a script file of a project without running it, with the same Lua or QuickJS that runs plugins, and reports the first syntax mistake with its line.
- `read_docs`: Reads the manuals that come with the app, so you can learn how PocketLight works instead of guessing: the plugin API (`plugins`), how the engine draws a frame (`rendering`) and the project file formats (`pocketlight`).
- `read_console`: Reads the newest lines of this MCP server's own console: every call made to it with its time, tool, input, result, milliseconds and, for a failure, the error code and hint.

### Voice tools

- `voice_line`: Sends one line, or up to 12, for the user to act out with their own voice: the words to say and a delivery note such as "panicked, barely a whisper".
- `voice_status`: Lists the voice lines of a project with the state of each one: waiting for the user, a take recorded but not kept yet, kept (with its file) or skipped.
- `voice_feedback`: Puts a short note from the director under the take that waits for review in the Voice panel, for example that it was too quiet.
- `voice_clear`: Takes every voice line of a project off the Voice panel, whether waiting, recorded, kept or skipped.

### Write tools

- `ui_kit`: Explains kb.ui (in-game controls) and shows a project's controls.lua.
- `audio_kit`: Explains kb.audioListener and the pos, doppler, refDistance and rolloff options of kb.playAudio and kb.setAudio, and shows the audio lines of a project's main.lua.
- `path_kit`: Explains kb.path (grid A* and waypoint graphs) and shows the kb.path lines of a project's main.lua.
- `read_saves`: Lists the save slots and high-score boards of a project.
- `set_controls`: Writes controls.lua, the in-game controls of a Lua project.
- `write_file`: Creates or replaces a whole text file (script, scene, map, entity).
- `replace_in_file`: Replaces one exact piece of text that occurs once in a file.
- `save_progress`: Saves the progress notes of a project (notes/progress.md.txt) so the next chat, or another AI, continues where this one stopped.
- `lock_file`: Holds a file for one AI so another AI cannot write it.
- `unlock_file`: Gives a file back after lock_file.
- `file_locks`: Shows which files of a project are held by which AI, and the last files written over MCP with their versions and who wrote them.
- `edit_object`: Moves, rotates, scales, hides or shows an object listed in a scene file.
- `add_object`: Adds an object to a scene file.
- `set_enabled`: Switches a project on (it runs on the keyboard) or off.
- `undo`: Restores the version from before the last change (also a change saved in the Studio).

## AI workspaces and Pocket Guard (12.2.1 beta 46)

MCP changes go to a workspace copy (`ai_workspace/<project>`), shared by the AI and the person. Only the person merges it, on the AI (MCP) page. Merge checks the manifest and the syntax, keeps the old version in Pocket Guard (`pocket_guard/<project>`, 2 older versions, the newest one marked "This works" is never removed) and installs. A merged version that fails while starting is replaced by the old one and moved back to the workspace. No tool reads Pocket Guard. Tools: `workspace_status`, `workspace_tools`, `workspace_tool_save`, `request_merge`, `request_restore`, `job_status`. "Test copy" installs the workspace as `<project>.testcopy`, switched off and hidden from MCP, with its own saves; Merge and Throw away remove it. Tested on a phone. Not covered: PocketKey mods, themes and Studio edits do not use the workspace, and play_project runs the installed version.

## Scene look (12.3.0 beta 1)

`look` grades the whole scene. It is a scene file field and a `kb.scene` patch key. It is also set with the Look button in the Studio toolbar.

- A preset name: `"clean"`, `"warFilm"` or `"legacySunset"`. `false` is the same as clean.
- Or a table: `brightness` (-0.5..0.5), `contrast` (0.5..1.5), `saturation` (0..2), `tint` ([r, g, b], each 0..2), `vignette` (0..1). `preset` picks the starting values.

```lua
kb.scene(layer, { look = "warFilm" })
kb.scene(layer, { look = { saturation = 0.8, vignette = 0.3 } })
```

## 2D worlds: big cities (12.3.0 beta 6)

`kb.world2d` draws buildings per 16 x 16 chunk and, in `"iso"`, skips buildings completely behind taller ones (`occlusion`). Check it with `world:stats()`, the log line `world2d: N of M buildings are hidden` and the example `world2d_stress.lua`. MCP: `world2d_kit`. Tested on a computer with stand-ins for the app, not on a phone.

12.3.0 beta 13 adds depth to `kb.world2d`: `relief`, `lift`, unit bars, lights (worked out per corner, 8 at most), glow, lines and text; see PLUGINS.md and the example `world2d_depth.lua`. Checked on a computer: the shaders pass glslangValidator and the examples run against stand-ins for the app. The Kotlin was not compiled and nothing was run on a phone.

## Atlas editor, core (12.3.0 beta 16)

- New: the **Atlas editor** for 2D and 2.5D projects (`kb.world2d`), in the Studio toolbar. Layers, brush, shapes, fill, mirror, zoom, naming, PNG import and export, and a built-in "Make your first tank" guide.
- **Pack sheet** puts every sprite into `atlas/sheet.png`. A sprite keeps its cell number when you add, rename or delete others.
- 3D-only projects do not show the Atlas button.
- MCP: `atlas_info`, `atlas_view`, `atlas_draw`, `atlas_pack`.
- A sprite is `atlas/<name>.sprite.json` (32 to 256 pixels, up to 8 layers); up to 64 sprites. The sheet has 8 cells in a row and `atlas/sheet.json` keeps the order.
- Log lines start with `atlas:`.
- See-through pixels below half strength do not show on units; use a sprite with `soft = true` for those.
- **Not tested.** Not compiled, run or tried on a phone before release.

## 2D and 2.5D scenes (12.3.0 beta 17)

- New: **2D and 2.5D scenes**. In PocketLight's start screen (Games) pick **2D top-down** or **2.5D isometric**. The Scene tab has Hierarchy, Inspector and Project panels, move, rotate, scale, tile painting, atlas sprites by tap or drag, and Play in the same view.
- The map is `scenes2d/main.json`; a game shows it with `kb.world2d.load`.
- MCP: `scene2d_info`, `scene2d_edit`.
- Scene edits are written into the project at once; **Save & Run** applies them to the game.
- `local world, objects = kb.world2d.load("scenes2d/main.json", options)`: `objects[id]` is the unit, sprite, building or light with that name; `options` overrides `kb.world2d.new` fields. Lua only.
- Sprites are referred to by their atlas name and appear in the game after **Pack sheet**.
- The editor's picture of buildings and iso sprites is close to the game's, not pixel for pixel.
- Log lines start with `scene2d:` and `world2d.load:`.

## 3D pre-render (12.3.0 beta 17)

- New: **3D pre-render**. In the Atlas editor tap **3D → sprites**, pick a model (.glb, .obj or a mesh of the project), and the GPU draws it from 4, 8, 16 or 32 headings, top view or isometric.
- Units made from these frames turn by changing frame.
- MCP: `atlas_prerender`.
- Frames are sprites `name_00`, `name_01`, ... in neighbouring cells; frame 0 faces right, headings go clockwise.
- Lua: `world:unit({ sprite = cell_of_name_00, dirs = 8, turn = true })`. `kb.world2d.load` does this for you.
- If the model faces the wrong way, change **Turn front**.
- Log lines start with `atlas:`.

## Atlas editor: animation, night, buildings (12.3.0 beta 19)

- **Animation:** **+ Frame** in the Atlas editor, onion skin, play with 1 to 30 fps. Pack sheet shows the `world:anim` line to copy.
- **Pivot:** set the point a turret or wing turns around; Pack sheet centres it.
- **Team colour:** paint a layer named `team`, pick a colour, tap **Team copy**.
- **Night:** **Light** tool, **Night view**, and **Night sprite** for glowing windows in the game.
- **Buildings:** **Building** makes an isometric tower with lit windows (1 to 30 floors).
- **2D map:** brush size 1 to 9 and bucket fill when painting tiles.
- **MCP:** new `atlas_make` tool, `light` draw op, night view in `atlas_view`.
- Frames are sprites `name_00`, `name_01`, ... and share the 64 sprite limit.
- Night sprite: `world:sprite({ x = 5, y = 5, sprite = cell, size = 1, glow = true })` over the building.
- The pivot moves the picture inside its cell; anything pushed outside is cut and Pack sheet names it.
- **Not tested.** Not compiled, run or tried on a phone.

## 2D map editor: ground and shapes (12.3.0 beta 20)

- **Finger map editor, ground:** **Raise**, **Lower**, **Level**, **Smooth** and **Hill**, height 1 to 6. A drop of 2 or more is a cliff.
- **Shapes:** **Brush**, **Fill**, **Box**, **Road line** and **Pick**, for paint and for ground.
- **Eraser:** removes paint, or flattens the ground while a ground tool is chosen.
- The editor shows heights as shading, cliff lines and numbers. **Save & Run** shows them in the game.
- **MCP:** `scene2d_edit` can set ground `level`.
- `scenes2d/main.json` has `levels` ("x,y" to 1..6); `kb.world2d.load` applies them.
- **Not tested.** Not compiled, run or tried on a phone.

## Testing an AI version (12.3.0 beta 30)

While Test is open in the Studio, the MCP tools play_project, game_screenshot and read_log work on the test copy under the real project id. play_project may restart the run that Test started by itself, never one you started with Play. Not tested on a phone yet.

## Build a game as an APK (12.3.0 beta 37)

A full-screen Lua game (`display` and the `screen` permission) can be its own app. On the project's page tap **Export**, then **APK build**, and set the name, package ID, version and icon. Unpack the `-apk.zip` into a GitHub repository, push, and run **Build game APK**. The engine is already built, so the workflow only packs and signs the game. For your own signing key add the repository secrets `GAME_KEY_BASE64` and `GAME_KEY_PASSWORD` (key alias `game`). Over MCP the tool `export_apk` saves the same `.zip` to Downloads.

## Parent and child objects (12.3.0 beta 39)

- A scene object can have a `parent` (another object's id). Its position, rotation and scale are relative to the parent.
- The Studio lists objects as a tree. **Parent** on the selected object attaches or lets go and keeps the object where it stands. Deleting a parent keeps its children in place.
- Scene files save `parent`. MCP `edit_object` sets it (stored values are not converted, so send relative pos, rot and scale too); `scene_objects` shows it.
- Lua and JavaScript: see PLUGINS.md.
- **Not tested.** Not compiled, run or tried on a phone before release.

## Sprites in 3D scenes (12.3.0 beta 40)

`sprite` is a built-in shape, like `quad`: a flat picture standing in the 3D world. It is 1 wide and 1 high (use `scale`), `pos` is where its
feet are, and it turns to face the camera while staying upright. Models in front hide it and it hides what is behind it.

    { "id": "tree1", "model": "sprite", "pos": [3, 0, -8], "scale": [2, 3, 1],
      "material": { "texture": "pictures/tree.png" } }

- Give it a PNG with a see-through background. Pixels under half alpha are left out (`material.alphaCut` changes that); soft edges are not blended.
- It keeps the picture's colours (unlit). Set `material.unlit: false` to light it.
- The object's own y rotation is ignored.
- `add_object` and `edit_object` (MCP) take it like any other model. The diagnostics report has a `3D sprites` line.
- Not yet: sprite sheets, tile maps, a fixed 2.5D camera and tap picking. **Not tested on a phone.**

### Tap picking (`kb.scenePick`, 12.3.0 beta 41)

`kb.scenePick(sceneId, x, y, width, height)` gives the id of the nearest object under the point, or nil. x and y are measured from the top left of the scene view, width and height are its size. Each object counts as an unrotated box of its scale.

## Simple shadows, contact shading, scroll and MatCap (12.3.0 beta 50)

- Scene options, also buttons and sliders in the World panel: `dropShadows` (`off`, `blob`, `flat`), `dropShadowStrength` (0 to 1), `shadowFloor` (height of the floor for `flat`), `contactShading` (0 to 1).
- `blob` puts a soft round shadow under each object within 60 units of the camera (128 at most). `flat` draws each object again, squashed onto the floor along the sun; it needs a directional light and a flat floor, and costs one draw call per surface. Ground, floors and objects wider than 20 units cast neither.
- `contactShading` works for the four objects nearest the camera and shows on lit surfaces (it darkens ambient light only).
- Material fields, also under the selected object: `scroll` (`[u, v]` pictures per second), `matcap` (true: the object's picture is read as a MatCap and drawn unlit), `dropShadow` (false: no simple shadow). Objects with `scroll` or `matcap` are not instanced or merged.
- Not tested: not compiled or run by the author.

## World settings in code-built games, and saving (12.3.0 beta 51)

- A World panel change in a running game's scene is written into `studio/world.json` of the plugin (only the changed keys, same names as the scene options). The engine lays it over every scene of that plugin, so it wins over the game's code. **Use the game's own settings** clears it. Object changes are kept too, see below.
- With `timeOfDay` on, the bloom threshold is raised above the brightness of the sky (at most 0.98).
- Play with unsaved changes asks first. The scene's Save button saves the plugin.

## 12.3.0 beta 51: reflection pictures, edge shine, ground mist

- A lit object with `material.envMap` (a 2:1 picture, or a cube map as a 6:1 strip or 4:3 cross) and `material.reflect` above 0 shows the picture. No shader file is needed. In the Studio: **Materials > Env map** (or **Reflection picture**), then the **Reflection** slider. An object with its own shader file keeps that file's look.
- Scene option `edgeShine` (0 to 1), **Shine at edges** in the World panel: stronger highlights at grazing angles. Blinn-Phong lighting only.
- `fog.mist` (0 to 1), **Ground mist** in the fog settings: drifting mist about 1.25 units deep above `fog.heightBase`. It needs fog switched on and redraws the scene every frame.

## 12.3.0 beta 59: vertex fog and fog cards

Both are off unless a game turns them on. Set them inside `fog`, in a scene file or in `kb.scene`.

- `fog.vertex = true` (**Vertex fog** in the fog settings): fog is worked out at the corners of triangles, which costs the graphics chip less. Very large triangles can look uneven. A shader file built on the engine's lighting follows it too.
- `fog.cards`: up to 64 soft see-through patches that face the camera and fade out when you get close. Each is `{pos = {x, y, z}, size = 8, color = {0.75, 0.78, 0.82}, alpha = 0.25}`. With cards and no `density`, there is no distance fog. In the Studio, **Fog cards** places six around the middle of the map.
- Big overlapping cards cost the graphics chip a lot, so use few.
- Check with `kb.supports("vertexFog")` and `kb.supports("fogCards")`.

## 12.3.0 beta 61: less CPU work for 3D scenes

Nothing to change in a game.

- Merging of still objects now rests when it saves few draw calls, and is tried again later. The report then says merging is resting.
- The list of visible objects stays when a game adds or removes objects, so hidden objects are still skipped without being walked.
- The positions of moved objects are worked out on spare cores. Always on since 12.3.0 beta 63. The report line starts with `3D extra cores`. AI assistants see it with `read_perf`, view `report`.
- Tested: not compiled or run on a phone when written. Unit tests: `SceneCpuBeta61Test`, `SceneInPlaceTest`.

## 12.3.0 beta 60: Gouraud lighting

Off unless a game asks for it: `lighting = "gouraud"` in a scene file or `kb.scene`, or **Gouraud** in the lighting choice of the World panel.

- The lights are added up at the corners of triangles, not at every pixel. It costs the graphics chip less and looks soft, with no highlights.
- Big flat pieces with few corners show lamps badly. Cut a large floor into smaller pieces if a lamp should make a round spot on it.
- Sun shadows still work. The back side of a two-sided surface, and objects with their own shader file or a reflection picture, are lit per pixel as Lambert.
- It needs OpenGL ES 3 with 256 vertex uniform vectors. Other phones show Lambert.
- Switching it while a game runs builds the shaders again, which can cause one short pause.
- Check with `kb.supports("gouraud")`.

## 12.3.0 beta 51: object changes in a game made by code

- In the Studio, a change to an object of a scene that the game's code makes is kept in `studio/objects.json`: position, rotation, size, visibility, parent, material, added and deleted objects. Press **Save**.
- Each field is kept with the value the game had (`from`) and yours (`to`). Yours wins. Collision follows, see below. Positions your own script stores stay where the code put them: read `kb.sceneEdits`.
- **Use the game's own objects** removes the kept changes. A deleted object comes back on the next start.

### Studio changes and your game (12.3.0 beta 51)

- The Studio's value wins over the game's. An object the game changes three or more times in one run (pos, rot) keeps moving, shifted by your change.
- Static `kb.physics` and `kb.nav` boxes and meshes belong to the scene object whose real size holds them and fits best. They follow it when it is edited. Terrain triangles flat under an object stay.
- The Inspector's **While playing** choice (Auto, Stays, Moves) overrides the automatic guess.
- Over MCP: change `studio/objects.json` with `write_file` or `replace_in_file`. Shape: `{ "<layer id>": { "<object id>": { "from": { "pos": [x,y,z] }, "to": { "pos": [x,y,z] }, "mode": "stay" } } }`. `mode` is `"stay"`, `"move"` or left out (Auto). It is read on the next Play.
- Static `addBody`, `addHull` and `addCompound` bodies follow too. An uneven stretch turns a ball or capsule into a solid hull of the same stretched shape.
- `addTerrain` bodies, and `terrainHeight`, `terrainNormal`, `terrainSlope`, `terrainDig` and `terrainFill`, follow the terrain object with the same file, pos and scale.
- A mesh from `terrainMesh`, passed on to `addMesh` with its `terrain` and `at` keys, follows that terrain.
- Link collision to an object: `object = "id"` (add `layer = "..."` if two layers share the id) on a box of `addBoxes`, or in the options of `addMesh`, `addBody`, `addHull`, `addCompound`. `object = false` never moves. Without a link the object is guessed from position. The log says how many parts were linked, fixed and guessed.
- `kb.sceneGet(layer, id)` returns `{ id, model, pos, rot, scale, visible, parent }` as it is now. Read it instead of keeping your own copy of a position.
- Objects added in the Studio are solid boxes in every physics world and in navmeshes that the script fills. `"collider": false` in the object's `add` table turns that off.
- A navmesh from `kb.nav.load` is rebaked with the changes on the next `find`.
- `kb.sceneEdits(layer)` returns `{ [id] = { pos, rot, scale, visible, was, gone, added } }` (only what was changed). Use it when your script does its own collision.

## Safe graphics (12.3.0 beta 52)

The way back when a scene is too heavy to open. On the project page (PocketLight, My projects, the project) tap **Safe graphics**, or call `set_enabled` with `safe_graphics: true` over MCP. Shadows, blob and flat shadows, contact shading, bloom, ambient occlusion, sky and ground light, motion blur, rim light, edge shine, sun-coloured fog and the quality preset are then off, over whatever the code, the scene file or the World panel ask for. Fog, sky, looks, materials and custom shaders are not changed. Nothing in the project is rewritten, except that a scene file saved while it is on stores what you see. The log says `safe graphics on` or `off`. Not tested on a phone.
