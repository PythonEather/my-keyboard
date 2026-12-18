# How PocketLight renders: the engine wiki

For people and AI assistants who write games. It was written by reading the engine source at 12.2.0 beta 27. Where it disagrees with an older text, the source wins.
It describes behaviour, not a promise of speed: nothing here was measured on a phone while writing it.

The API (every field and function) is in the `plugins` manual. The file formats are in the `pocketlight` manual. This manual says what happens inside.

## 1. The short version

- The engine is small and written for cheap phones. It is a forward renderer on OpenGL ES 2.0, with an OpenGL ES 3.0 path for instancing.
- A game screen is a `gl` layer. It can hold a fragment shader (a background, a raycaster, a raymarcher), a `scene` (the 3D engine), or both.
- Lighting is per pixel Blinn-Phong: ambient, up to 8 lights, one sun shadow, fog.
- Physics is Jolt Physics (`kb.physics`). It is not part of the renderer; it moves scene objects through ordinary `kb.scene` patches.
- World: right-handed, +Y up, a camera with yaw 0 and pitch 0 looks toward -Z, angles in degrees, matrices column-major.

### What it does NOT do

Do not plan a game around any of these:

- No normal maps, roughness or metalness maps, and no physically based shading.
- No bloom, depth of field, motion blur or any other post effect for the 3D scene.
- No shadows from point lights. Only the first sun light casts a shadow.
- No morph targets (blend shapes), no Draco or meshopt compressed models.
- No occlusion culling (only view culling, draw distance and near-first sorting).
- No automatic level of detail and no automatic map streaming.
- No gamma correction, tone mapping or HDR: colours are used as written and clip at 1.
- No additive blending for particles.

## 2. Who does what

Three parts take part in a frame:

1. **The mod's script** (Lua or JavaScript). It never calls OpenGL for the 3D engine. It describes a scene once with `kb.overlay` and then sends small patches with `kb.scene`.
2. **The scene store.** It holds the live state of every scene, one per plugin and layer id. A patch changes the state; it does not draw.
3. **The GL thread** of the layer. It takes a snapshot of the state and draws it. The same snapshot is reused until a patch arrives.

So a `kb.scene` call is cheap compared with rebuilding the overlay, and calling it more often than frames are drawn is wasted work.

A new `kb.overlay` starts the scene again from its description: everything patched before is lost. Call `kb.overlay` once, then patch.

The classes, if you are reading the source: `GlLayer.kt` (GL view, thread, frame loop), `Scene3dState.kt` (scene and patches), `Scene3dHost.kt` (live scenes), `Scene3dRenderer.kt` (drawing), `Scene3dShaders.kt` (GLSL), `Scene3dModels.kt` (loaders), `Scene3dSkin.kt` (bones), `AnimMachine.kt` (state machines), `Scene3dInstancing.kt`, `Scene3dShadow.kt`, `Scene3dEffects.kt` (options, sun matrix, culling), `GlQuality.kt` and `GlTiers.kt` (governors).

## 3. The frame loop

The GL thread of a layer repeats:

1. If the layer is paused, has no size or is not prepared: sleep about 30 ms.
2. Decide whether anything changed. A frame is drawn when the layer just woke, its size changed, live data arrived, the shader is animated, the scene is moving, or tiles are pending. Otherwise the last picture stays on screen and the thread sleeps about 16 ms. **A still scene costs nothing.**
3. Draw.
4. Govern: adjust resolution and quality tier from the frame cost and the heat.
5. Pace: wait for the display vsync at which the next frame is due.

Every 3D layer asks for 60 fps, whatever `fps` the plugin set. Heat and the quality tier can lower that ceiling. The plugin's `fps` (30 when it sets none) is still used as the **budget** the governors judge a frame against: a game with `fps: 30` is stepped down only when frames take close to 33 ms.

"Moving" means something changes by itself: a playing or fading skeleton clip, particles, or a material shader that reads the time. Moving a camera or an object with `kb.scene` causes a redraw through the patch.

## 4. Inside one frame of a layer

1. A framebuffer is chosen: the screen, or a smaller buffer when resolution is scaled or the frame is turned to landscape.
2. It is cleared with the layer's `clear` colour.
3. The scene snapshot is read and the camera is computed.
4. The layer's own `frag` runs (full screen). A scene layer without `frag` draws nothing here.
5. The layer's own mesh, if any, is drawn.
6. The 3D scene is drawn into the **same** colour and depth buffer.
7. A scaled frame is stretched to the screen in a last pass.

Because of step 6, a raymarcher or raycaster that writes `gl_FragDepth` shares depth with the 3D objects. The `plugins` manual has the uniforms and the depth formula.

## 5. Inside the 3D scene draw

In this order:

1. **Sync.** Models the scene lists are loaded; models it no longer lists are removed from the GPU.
2. **Collect.** Every visible object is turned into surfaces (one per model part, that is per material). Hidden objects, objects beyond the draw distance and, with culling, objects outside the view are dropped. Particles are added here as objects.
3. **Sort.** See-through surfaces are sorted far to near. With culling, solid surfaces are sorted near to far.
4. **Group** surfaces for instancing.
5. **Shadow pass** (only with `shadows` and a sun).
6. **Sky** (only with `skybox`).
7. **Uniforms**: camera, ambient, fog, lights, sky and ground colours, shadow matrix.
8. **Mirror floor** (only when an object has `material.mirror`): everything above the floor is drawn upside down, then the floor is blended over it.
9. **Solid surfaces**: instanced groups first, then the single ones.
10. **See-through surfaces**, far to near, blended, without writing depth.

A surface is see-through when its final alpha is below 1 (object colour times material). Sorting is per object, so two large see-through objects that cross each other can be drawn in the wrong order. Leaves and fences should use `alphaCut` instead of alpha blending.

With `depth: false` there is no depth test, no shadow and no mirror, and surfaces simply paint over each other.

## 6. The camera

- `pos`, `yaw`, `pitch` (-89.9 to 89.9), `roll`, `fov` (vertical, default 60), `near` (0.05), `far` (200).
- `target` makes the camera look at a point and overrides `yaw` and `pitch`.
- Positive yaw turns left.

Depth precision is limited on cheap GPUs. If far surfaces flicker against each other, raise `near` (0.2 to 0.5 is fine for most games) and keep `far` no larger than needed.

In the Studio, the docked scene view uses its own orbit camera and ignores the plugin's camera. Play uses the game's camera.

## 7. Models

- Files: `.obj` with `.mtl`, `.glb`, `.gltf` with `.bin` and pictures. Built-in shapes: `cube`, `plane`, `sphere`, `cylinder`, `quad`.
- No fixed number of models per scene (the plugin's memory budget is the limit, see `docs/POCKETLIGHT.md`); 600,000 vertices and 16 MB per file. A cheap phone needs far less.
- A loaded model is a list of parts, one per material, with positions, normals and texture coordinates. (0,0) is the bottom-left of the picture.
- `rotate`, `center`, `fit` and `scale` are applied once when the model is loaded.
- Terrain files (`terrain/<n>.json`) are models too: a height grid of one colour, centred on the origin.

One part is at least one draw call. A model with 20 materials costs about 20 times the draw calls of a model with one. Merge materials in the modelling tool.

**Model order and lower detail (12.2.0 beta 61).** When a model goes onto the GPU, every part passes through meshoptimizer once (on the copy for the GPU: the file, the `.plpack` and the model editor are not changed):

- The triangles are put in the order the GPU's vertex cache likes, and the vertices in the order they are first used. The picture is the same; the GPU runs the vertex shader fewer times and reads memory in order. A see-through part is left as it is, because the order of its triangles is part of how it looks. The model editor's own view is not reordered. Always on since 12.2.0 beta 63 (the Diagnostics switch is gone).
- A part of 200 to 60,000 triangles gets up to two copies with fewer triangles (aiming for about half, then about a fifth, and never more than 85% of the level before; a copy that would save less than 15% is not made). A copy uses the vertex buffer of the full part and adds only its own index buffer. The simplifier may move the shape by 2% (level 1) and 6% (level 2) of the part's size, and keeps normals and texture coordinates in mind. Always on since 12.2.0 beta 63 (the Diagnostics switch is gone); a scene can still turn it off with `lod: false`.
- Every frame, an object whose model has copies is drawn from level 1 when a ball round its box covers less than 16% of the screen height, and from level 2 below 7%. It leaves a level again only when it covers 25% more than where it came in, so an object on the border does not flicker. The size comes from the camera's field of view, so zooming in (a scope) brings the full detail back. Orthographic cameras always draw the full model. Parts without a copy at a level are drawn as the level before.
- `lod: false` in the scene options keeps a scene at full detail. `kb.scene({ lod = false })` works at any time; the copies stay on the GPU. `kb.supports("sceneLod")` tells a plugin the app has it.
- Instancing still works: objects at the same level share a call, different levels are different groups.
- It costs time when a model is loaded (a model of a few thousand triangles: a few milliseconds; not measured on a phone yet), nothing per frame except a distance calculation for each object that has copies. It cannot lower the cost of script code: if the script side is the bottleneck, `read_perf` will say so and this will not change the frame time.

An object's rotation `[x, y, z]` is applied as Y, then X, then Z (yaw, pitch, roll).

## 8. Materials

An object's `material` overrides what the model file says: `color`, `emissive`, `specular` (0 to 4), `shininess` (1 to 512), `texture`, `unlit`, `doubleSided`, `alphaCut`, `reflect` (0 to 1), `mirror` (0 to 1), `shader`.

- `unlit`: colour times picture, no lights. Fog and emission still apply. It is the cheapest way to draw.
- `reflect`: mixes in the sky and ground colours, stronger at grazing angles. It is not a real reflection.
- `mirror`: a real upside-down second drawing of the scene above one flat floor. It roughly doubles the solid draw work.
- Named material slots (`materials` in a scene file) let many objects share one definition.

## 9. Lighting, exactly

For each pixel of a lit surface:

```
base    = colour x picture            (the pixel is discarded when base.a < alphaCut)
base    = shade(...)                  (only with a material shader file; it runs just before the alpha test)
light   = ambient
light  += mix(ground, sky, normal.y * 0.5 + 0.5)          with gi
light  *= 1 - aoStrength * (1 - clamp((height - aoGround) / aoHeight, 0, 1))   with ao
for each light:
    light += colour * max(dot(normal, L), 0) * attenuation
    spec  += colour * pow(max(dot(normal, halfway), 0), shininess) * specular * attenuation
colour  = base x light + spec
colour  = reflection mix, then + emissive
colour  = fog mix
```

- A back face flips its normal, so double-sided surfaces light correctly.
- Sun: `dir` is the way the rays travel. No distance fall-off.
- Point light with `range` r: attenuation is `(1 - d^2/r^2)^2`, zero at r.
- Point light with `range` 0: `1 / (1 + d^2)`. It becomes dark very quickly; set a range.
- Fog: the amount left of the surface colour is `exp(-(density x distance)^2)`. This is squared exponential: almost nothing happens near the camera and it closes in quickly further out. A density of 0.02 leaves about 85% at 20 units and 37% at 50.
- `ao` is by **height only**. It darkens ambient light near a ground height; it does not know about corners.

At most 8 lights are read. The quality tier can cut that to 4 or 2, and the lights are taken **in the order of the list**: put the sun and the important lights first. Every light costs every pixel, even when it is far away.

Most of the lighting maths runs in 16 bit precision; positions, distances, the shadow lookup and fog distance stay in full precision.

## 10. Shadows

- Only the first directional light casts them. `shadows: true` or `{ strength (0.65), size (1024, 256 to 2048), area (20), baked, center }`.
- The sun's view is a square box of half size `area`, placed in front of the camera. Outside it nothing is shadowed.
- A smaller `area` gives sharper shadows for the same `size`.
- The box moves in whole texels, so edges do not crawl while the camera moves.
- Normal quality reads 9 points per pixel (soft edge); Low and Medium tiers read 1 (hard edge). The tier's choice is built into the shader when the 3D program is made, so it applies the next time the game screen opens.
- `baked: true` with `center` draws the shadow picture once and reuses it. It is redrawn when solid objects move; skeleton animation alone does not update it.
- With shadows on, objects outside the view are still collected so they can cast a shadow into it.
- Thin or floating gaps near contact points come from the offset that prevents striped self-shadows.

## 11. Sky

`skybox: true`, a preset name (`day`, `sunset`, `night`, `overcast`) or `{ preset, top, horizon, bottom, sun }`. It is a gradient with the glow of the first directional light. It does not light anything by itself; use `ambient` or `gi` to match it, and a fog colour close to the horizon colour.

## 12. Visibility and culling

- `culling: true` drops objects whose bounding box is wholly outside the view, and draws solid surfaces near to far so hidden pixels are skipped.
- `drawDistance` drops objects further than that, measured to the nearest edge of the object's box, so a big ground plane is not lost. Dropped objects cast no shadow.
- The Low tier has its own draw distance of 100. A scene's own value is cut to it.
- Skinned models get a wider culling box, because limbs leave the resting box.
- Far objects draw from lower-detail copies of their models (`lod`, 12.2.0 beta 61, see section 7). Culling and the draw distance are checked first.

There is no occlusion culling: a house behind a wall is still sent to the GPU. Hide far rooms yourself with `visible`.

## 13. Instancing and draw calls

On OpenGL ES 3.0, surfaces that share a model part and its settings (texture, unlit, double sided, alpha cut, reflect) are drawn with **one** call. Colour, emission, specular, shininess and position may differ.

- A group needs at least 3 surfaces. There is no limit on the number of groups.
- Never grouped: skinned parts, mirror floors, surfaces with a material shader.
- No fixed number of objects, with or without instancing. The plugin's memory budget is the limit.
- Solid surfaces are sorted by material (shader file, picture, model part, flags) and then near to far, so the GPU changes its state less often. Always on since 12.2.0 beta 63.
- On OpenGL ES 3.0 the four numbers of a group (picture yes or no, unlit, alpha cut, reflection) are written once a frame into one uniform buffer and bound per group. If the phone refuses the buffer, the four plain uniform calls are used. Always on since 12.2.0 beta 63. `read_perf` and the diagnostic report say which one is in use.

To go fast: reuse a few models many times, share textures, keep materials few. 500 crates of one model are cheap; 500 different models cost far more memory and load time and 500 different textures are expensive.

## 14. Skeletons and animation

- A `.glb` / `.gltf` with a skin moves its vertices on the GPU: up to 4 bones per vertex.
- Up to 64 bones per skin. A phone with little vertex uniform space holds fewer; then the model is drawn in its rest pose and the Script log says so.
- Up to 64 clips per file, up to 16 extra animation files per model.
- `anim` plays a clip with cross-fades; `pose` turns single bones on top.
- `anim = { machine = ... }` is a state machine: define it once, then send only numbers (`params`, `trigger`). Limits: 4 layers, 16 states and 64 transitions per layer, 8 clips in a blend state, 16 parameters.
- The bones of each animated object are computed on the CPU each frame, then applied on the GPU. A crowd of skinned characters costs CPU time and one draw call each.

## 15. Particles

3D particles are camera-facing squares drawn through the instanced path, see-through, without depth writes and without additive blending. They cast no shadows, are not saved in scene files and are not in the Studio's CPU preview.

Per tier: High 16 emitters, 256 each, 800 in a scene; Medium 128 each, 400, 80% of the rate; Low 64 each, 160, half the rate. If they cost more than about 2 ms of processor time, the spawn rate is thinned automatically.

The expensive part is pixels, not count: one smoke puff covering the screen costs more than a hundred sparks.

## 16. Material shader files

A material may name a shader: `material: { shader: "shaders/pulse.frag" }`. The file (`.frag` or `.glsl`, at most 16,000 characters) holds this function, with no `main` and no `#version`:

```glsl
vec4 shade(vec4 base, vec3 world, vec3 normal, vec2 uv, float time) {
  float wave = 0.5 + 0.5 * sin(world.x * 2.0 + time * 3.0);
  return vec4(base.rgb * (0.7 + 0.3 * wave), base.a);
}
```

It returns the colour that is then lit. Lights, shadow, reflection, emission and fog stay the engine's.

- The code must be GLSL ES 1.00.
- `time` is in seconds and starts again every hour. A shader that reads it makes the scene draw every frame.
- If a new version does not compile, the last one that did stays in use; with none, the built-in shader is used. The Script log says why.
- Such a surface is never instanced.
- Loops, `pow`, `sin`, noise and picture reads in a shader that covers much of the screen are what makes a cheap phone slow.

## 17. Staying fast: the three governors

All work by themselves. A game cannot fight them and should not try.

**Resolution.** Each layer has a ladder of resolution steps (each step about 0.85 of the one before; 0.93 with smooth scaling). Ten frames in a row over 90% of the budget: one step down. A long stretch (150 frames or more) under half the budget: one step up. The step is remembered for the next start.

**Quality tier.** Chosen at start from the phone's memory (2 GB or less: Low; up to about 3.5 GB: Medium; else High) unless fixed in Settings. In auto it moves down after about 300 slow frames with the resolution already at its lowest, and up after about 1800 easy frames at full resolution.

| Tier | Lights | Max resolution | Max fps | Draw distance | Sun shadow |
|---|---|---|---|---|---|
| Low | 2 | 0.7 | 30 | 100 | 1 read |
| Medium | 4 | 1.0 | 60 | none | 1 read |
| High | 8 | 1.0 | 60 | none | 9 reads |

**Heat** (Android 10+): moderate caps 30 fps and 0.85 resolution, severe 20 fps and 0.7, critical 12 fps and 0.5.

**Scene `autoQuality: true`** is separate and only touches shadows: after sustained late frames, half size shadows, then none.

`kb.quality()` returns the tier in force (`"low"`, `"medium"`, `"high"`).

## 18. Making a game run well on a cheap phone

In rough order of effect:

1. Fill rate. Fewer lights, small see-through areas, a cheap or no background shader.
2. Draw calls. Few materials per model, few different models, shared textures.
3. `culling: true` and a `drawDistance` hidden by fog.
4. Shadows off, or small `size`, small `area`, or `baked`.
5. Small textures. 512 by 512 is plenty for most surfaces.
6. Send `kb.scene` patches only for what changed, at most once per frame, in one patch and not in many.
7. Move physics objects with `bind`, so the engine sends one patch for all of them.
8. Spread heavy script work with `kb.slice`; a long script call delays everything else on the script side.

Measure, do not guess: the performance line (Diagnostics) shows fps, frame time, resolution factor, heat, scene time, draw calls and script time.

## 19. Physics and the picture

`kb.physics` runs Jolt on fixed 1/60 s steps (at most 5 per `step` call). It knows nothing about the scene. `bind = { layer, object }` ties a body to a scene object; after each step the engine sends one patch with the new positions.

Collision shapes are separate from what you see. Make walls and floors with `addBoxes` or `addMesh`; give `addBody` only to things that move. The Studio preview does not run physics.

## 20. When something looks wrong

| You see | Likely reason |
|---|---|
| Nothing at all | Camera inside or behind the object; `near`/`far` wrong; model failed to load (read the log) |
| Black model | No light reaches it: add `ambient` or a sun |
| Model lies on its side | The file is Z-up: `rotate: [-90, 0, 0]` on the model |
| Model too big or tiny | Use `fit` |
| Objects missing after the 256th | Phone without OpenGL ES 3.0, or instancing off |
| Character stands rigid | Too many bones for this phone, or a wrong clip name (read the log) |
| Lights missing on one phone | Quality tier cut the light count; order lights by importance |
| Blurry picture | The resolution governor stepped down: the frames are too slow |
| Changes vanish | Something called `kb.overlay` again |
| Surfaces flicker | Two faces in the same place, or `near` too small for the distance |
| Shadows stop at a line | Outside the shadow `area` |

## 21. Testing over MCP

- `play_project` then `read_log`. In a background run nothing is drawn, so no picture, frame time or GPU behaviour is tested.
- `check_shader`, `check_particles`, `check_anim`, `check_syntax` test files without a screen.
- `scene_objects` reads a scene **file**, not the running game.
- A shader that passes the text check can still fail on the phone's compiler: `shader_status` says what happened.
- Only the person holding the phone can say how it looks and how fast it is. Say what you have not seen.
