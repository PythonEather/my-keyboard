# Baseline numbers

Every later step is compared with these lines. They can only come from the phones, so the table is filled from the reports.

## How to take them (the same way every time)

1. Install the **release** build (not debug) and let the phone rest for a few minutes. Same phone, same Android settings, battery
   above 50%, not charging, screen brightness fixed.
2. Diagnostics: turn on **Collect timings**. Open the keyboard once, so the start numbers are counted.
3. **Scene tests:** add the example plugin **Benchmark: 3D scene** (Plugin Studio, Examples). Set "Objects" to 100 and turn on "Run
   the test when the keyboard opens". Close the keyboard, open it in any app, and leave it alone for the test length (20 s). A
   message says the line was saved. Turn the test off and on again for the next count: 500, then 2000.
4. **Typing burst:** Diagnostics, Benchmarks, "Typing burst test". Type the sentence in the box, tap Finish.
5. Diagnostics, **Share report**. Send the whole report: the saved lines are at its end under "Benchmarks".
6. Do it on both phones (the Redmi 9C and the other one; the plan asks for one 32-bit and one 64-bit phone).

Up to alpha 16 the 500 and 2000 object runs drew only the first 256 objects (the scene limit) but sent every change, so the line says
"256 drawn, the limit". From alpha 17 (instanced drawing, limit 2048) the same runs draw all of them and the line says how many
instanced calls that took. To compare with the old drawing, switch "Instanced 3D drawing" off and run again.

## Live numbers (beta 8)

`kb.glDebug(true)` now shows, besides fps and frame time: `scene` ms, `draws` (and `inst`), `gl calls` of the object paths, `objs` and
`script` ms per second. Use it on the same **Benchmark: 3D scene** runs (100, 500, 2000 objects) and write the line next to the table
row. The question to answer from it: is the frame time spent in `scene` (shader and draw cost) or outside it (composition and frame
pacing)? If `scene` is a small part of the frame ms, changing the draw path will not help much.

From beta 9 the scene lines end with the scene numbers of the whole run, and the example **Benchmark: 3D scene (Lua)** keeps the objects still
(only the camera orbits). Use it for the drawing cost, and the same example with "Move a quarter" on, or the JavaScript one, for the
script cost. Turn safe mode off before a run.

## Start wait (alpha 16)

The cold start has a long wait between the end of onCreate and Android's first request for the keyboard view (12 s, 2.3 s, 24 s and
33 s in four reports). To see what happens in it:

1. Diagnostics: turn on **Collect timings**.
2. Restart the keyboard process (Settings, Apps, Expressive Keyboard Pro, Force stop), then open the keyboard in any app.
3. Wait for the first keyboard. Diagnostics, **Share report**. Send the block "Start wait probe". Do it three times, because the
   wait changes from start to start.

## Start numbers (alpha 18)

From alpha 18 the report has the line "Keyboard ready after Android asked for it". The cold start lines count the time before anybody asked for
the keyboard, so they grow with how long the person waited: 5.7 s (alpha 9), 37 s (alpha 10), 15 s (alpha 12), 26 s (alpha 15), 34 s (alpha 16), 56 s (alpha 17). In the alpha 16 and
17 reports Android called `onStartInput` after 0.2 and 1.2 s and asked to show the keyboard after 31 and 56 s, and the keyboard took 145 and
74 ms to show once asked. Compare "Keyboard ready" between versions, and read the cold start lines only together with the
"Android called us at" line.

## Table

| Run | Phone | Version | Frame avg / p95 (ms) | Slow frames | Key handling avg (ms) | Java gc runs | PSS (MB) | Battery / heat (start to end) |
|---|---|---|---|---|---|---|---|---|
| scene 100 | second phone | | | | | | | |
| scene 500 | second phone | | | | | | | |
| scene 2000 | second phone | | | | | | | |
| typing burst | second phone | | | | | | | |
| scene 100 | Redmi 9C | alpha16 | 16.0 / 16 | 0.1% | n/a | 6 | 90 | 2% charging, 34.6 to 34.6 °C, heat 0 |
| scene 500 (256 drawn) | Redmi 9C | alpha16 | 17.1 / 33 | 6.1% | n/a | 16 | 90 | 2% charging, 34.6 to 34.3 °C, heat 0 |
| scene 2000 (256 drawn) | Redmi 9C | alpha16 | 22.9 / 50 | 26.5% | n/a | 43 | 87 | 2% charging, 34.5 to 34.5 °C, heat 0 |
| scene 2000 (2000 drawn, 1 instanced call) | Redmi 9C | alpha17 | 22.3 / 50 | 26.3% | n/a | 46 | 117 | 60%, 34.1 to 34.1 °C, heat 0 |
| scene 2000 (2000 drawn, 1 instanced call) | Redmi 9C | alpha18 | 21.6 / 50 | 25.4% | n/a | 42 | 96 | 100%, 33.8 to 33.8 °C, heat 0 |
| GL data feed 8192 numbers, 25% change, feed on | Redmi 9C | alpha18 | 29.0 / 83 | 25.4% | n/a | 36 | 122 | 100%, 35.2 to 35.2 °C, heat 0 |
| scene 500 (500 drawn, 1 instanced call), QuickJS, moving a quarter | Redmi 9C | beta8 | 17.8 / 33 | 9.0% | n/a | 25 | 98 | 3% charging, 34.2 to 34.2 °C, heat 0 |
| scene 2000 (2000 drawn, 1 instanced call), Lua, moving a quarter, setInterval | Redmi 9C | beta8 | 16.1 / 16 | 0.9% | n/a | 42 | 99 | 1% charging, 34.2 to 34.2 °C, heat 0 |
| scene 2000, Lua, moving a quarter, setInterval (scene avg 39.6 ms with a 1.8 s first frame, 241 scene frames) | Redmi 9C | beta9 | 16.1 / 16 | 0.7% | n/a | 41 | 85 | 59% to 58%, 36.9 to 37.2 °C, heat 0 |
| scene 2000, Lua, static, orbiting camera, setInterval (scene avg 19.8 ms, 364 scene frames) | Redmi 9C | beta9 | 16.0 / 16 | 0.5% | n/a | 59 | 80 | 58% to 58%, 37.5 °C, heat 0 |
| scene 2000, Lua, moving a quarter, frame event 30/s (scene avg 19.1: collect 14.8, sort+groups 3.4, rest 0.9; 469 scene frames) | Redmi 9C | beta10 | 16.0 / 16 | 0.4% | n/a | 53 | 112 | 54%, 35.4 °C, heat 0 |
| scene 2000, Lua, static, frame event 30/s (scene avg 18.8: collect 14.7, sort+groups 3.2, rest 0.8; 505 scene frames) | Redmi 9C | beta10 | 16.0 / 16 | 0.3% | n/a | 53 | 93 | 54%, 35.4 to 34.6 °C, heat 0 |
| scene 2000, Lua, moving a quarter, frame event 30/s (scene avg 16.6: collect 11.7, sort+groups 3.8, rest 1.2, snapshot 6.0; 522 scene frames) | Redmi 9C | beta11 | 16.0 / 16 | 0.3% | n/a | 40 | 98 | 52%, 34.7 to 34.9 °C, heat 0 |
| scene 2000, Lua, static, frame event 30/s (scene avg 10.0: collect 5.6, sort+groups 3.3, rest 1.0, snapshot 3.4; 548 scene frames) | Redmi 9C | beta11 | 16.0 / 16 | 0.3% | n/a | 15 | 96 | 52%, 34.9 °C, heat 0 |
| scene 2000 heavy (1600 instanced + 400 see-through, own colours, shadows, 8 lights), Lua, moving a quarter, frame event 30/s (scene avg 30.5: collect 7.9, sort+groups 3.3, rest 19.3, snapshot 4.6; 404 draws, 8482 gl calls; 395 scene frames) | Redmi 9C | beta12 | 16.0 / 16 | 0.5% | n/a | 36 | 114 | 43%, 33.4 °C, heat 0 |
| scene 2000 heavy, Lua, static, frame event 30/s (scene avg 24.5: collect 4.0, sort+groups 2.6, rest 17.9, snapshot 0.1; 404 draws, 8482 gl calls; 526 scene frames) | Redmi 9C | beta12 | 16.0 / 16 | 0.3% | n/a | 14 | 102 | 43%, 33.0 °C, heat 0 |
| GL data feed 8192 numbers, 25% change, feed off | Redmi 9C | alpha18 | 30.5 / 83 | 25.8% | n/a | 42 | 91 | 100%, 36.3 to 35.8 °C, heat 0 |
| GL data feed 8192 numbers, 25% change, feed on, packed lists in the JSON text | Redmi 9C | alpha19 | 30.9 / 83 | 25.0% | n/a | 49 | 98 | 93%, 38.5 to 37.8 °C, heat 0 |
| GL data feed 8192 numbers, 25% change, feed on, packed bytes after the JSON text | Redmi 9C | alpha20 | 21.2 / 50 | 17.0% | n/a | 20 | 99 | 89%, 37.0 to 37.0 °C, heat 0 |
| GL data feed 8192 numbers, 25% change, feed on, no boxing in toFloats | Redmi 9C | alpha21 | 18.4 / 33 | 13.9% | n/a | 17 | 87 | 82%, 34.9 to 35.1 °C, heat 0 |
| typing burst | Redmi 9C | alpha15 | 22.4 / 50 | 20.8% | 1.6 | 65 | 92 | 2% charging, 36.5 to 36.2 °C, heat 0 |

These Redmi 9C lines were taken at 2% battery while charging, not at the 50% and not-charging the method asks for, so the heat and battery
columns say little; the frame, collection and memory numbers are usable. The 2000 run is limited by the script sending its changes (92% of
its slow frames were the plugin call, the GL pass 1%), so it will not move much with drawing changes. The alpha 17 line draws all 2000
objects in one instanced call at the same frame time as the 256 of alpha 16 (88% of its slow frames were again the plugin call, the GL pass
4%); it was taken at 60% battery, not charging.

Rules for reading a new line against the baseline: a step is not done if the average frame time, the 95th percentile or the
Java collection count gets worse than the baseline by more than about 10% on either phone.

The two alpha 18 GL data feed lines are the same run with the feed on and off: the frame time did not change, and 91 to 93% of the slow frames
were the plugin call (53 to 102 ms for 8192 numbers) while the GL pass was 1 to 5 ms. The cost is the script turning the numbers into text and
the keyboard parsing them (alpha 19, packed number lists). Compare the next lines of this run with these two.

The alpha 19 line is no better than the alpha 18 lines (30.9 ms against 29.0 and 30.5): its packed bytes sat inside the JSON text, and the
parser spent its time on the escapes (stacks in `Integer.parseInt` and `String.fastSubstring`). Alpha 20 puts them after the JSON text.

The alpha 20 line is the first real gain from the packed lists (21.2 ms against 30.9 ms for alpha 19). 91% of its slow frames were still the plugin call (32 to 55 ms), with `GlSupport.toFloats` in one stack. Alpha 21 stops boxing a number per item there.

The alpha 21 line is a smaller gain (18.4 ms against 21.2 ms for alpha 20, one run each). The plugin call was still 98% of the slow frames (21 to 36 ms each). A second alpha 21 report after typing (49 key presses, Redmi 9C) gave key handling 2.9 ms on average, but press to next frame 55.8 ms on average (p95 82 ms), 7.7% slow frames (plugin call in 55% of them, UI thread in 43%), and these waits still on the main thread: `updateFieldEmpty` x35 (10 ms on average, 52 ms at most), `pickSuggestion` x8 (14 ms, 64 ms), `wordBeforePrevious` x6 (4 ms). The Lua JSON test: C parser 11.1 ms, Lua parser 11.3 ms for one parse of 500 objects (the same on this phone). Alpha 22 takes the first two waits off the main thread.

The alpha 22 report (Redmi 9C, 201 key presses): key handling 2.0 ms on average, press to next frame 47.5 ms on average (alpha 21: 55.8 ms with 49 presses), p95 98 ms, max 171 ms; 11.9% slow frames, none caused by plugin calls or the GL pass, 83% by the UI thread (drawing and measuring the key grid, and waiting inside `HardwareRenderer.nSyncAndDrawFrame`). `updateFieldEmpty`, `pickSuggestion` and `Subtypes.switchTo` are no longer on the main thread. Still asked on the main thread: `wordBeforePrevious` x81 (10 ms on average, 83 ms at most), `tryExpandShortcut` x4 (25 ms, 98 ms; two slow frames of 243 ms and 209 ms stood in it). Alpha 23 takes both off the main thread.

The alpha 22 start wait (Redmi 9C): 2790 ms until Android asked for the keyboard view, with `RhinoPluginRuntime.load` the biggest single item on the main thread in it (300 ms); the built-in calculator took 300 to 518 ms to load (reported by the user). Alpha 24 removes Rhino and runs the built-in plugins on QuickJS; the new report line "Plugin scripts (start of each, this run)" gives the start time of each plugin for the next comparison.
| scene 2000 heavy, Lua, static, frame event 30/s (scene avg 30.4: collect 6.5, sort+groups 4.1, rest 19.8, snapshot 0.2; 404 draws, 2045 gl calls; 423 scene frames; first run after a cold start, max 721 ms) | Redmi 9C | beta13 | 16.0 / 16 | 0.4% | n/a | 15 | 104 | 40%, 33.8 to 33.6 °C, heat 0 |
| scene 2000 heavy, Lua, moving a quarter, frame event 30/s (scene avg 24.0: collect 7.2, sort+groups 2.9, rest 13.8, snapshot 4.1; 404 draws, 2045 gl calls; 461 scene frames) | Redmi 9C | beta13 | 16.0 / 16 | 0.9% | n/a | 50 | 97 | 39%, 33.2 °C, heat 0 |
| scene 2000 heavy, moving a quarter, resolution 50%, no see-through, no shadows, 2 lights (scene avg 14.5: collect 9.9, sort+groups 3.5, rest 1.1, snapshot 5.2; 2 draws, 41 gl calls; 560 scene frames) | Redmi 9C | beta13 | 16.0 / 16 | 0.3% | n/a | 36 | 106 | 37%, 32.7 to 32.4 °C, heat 0 |
| scene 2000 heavy, moving a quarter, resolution 50%, no see-through, shadows, 8 lights (scene avg 14.6: collect 8.9, sort+groups 3.1, rest 2.6, snapshot 4.8; 4 draws, 82 gl calls; 417 scene frames in 15 s) | Redmi 9C | beta13 | 16.0 / 16 | 0.4% | n/a | 29 | 98 | 37%, 32.3 °C, heat 0 |
| scene 2000 heavy, moving a quarter, resolution 50%, see-through, shadows, 2 lights (scene avg 25.0: collect 7.2, sort+groups 3.3, rest 14.5, snapshot 4.2; 404 draws, 2044 gl calls; 342 scene frames in 15 s) | Redmi 9C | beta13 | 16.0 / 16 | 0.7% | n/a | 34 | 99 | 37%, 32.0 °C, heat 0 |
| scene 2000 heavy, moving a quarter, resolution 50%, see-through, no shadows, 2 lights (scene avg 25.1: collect 7.7, sort+groups 3.3, rest 14.0, snapshot 4.7; 402 draws, 2004 gl calls; 332 scene frames in 15 s) | Redmi 9C | beta13 | 16.0 / 16 | 1.6% | n/a | 33 | 101 | 36%, 31.5 to 32.0 °C, heat 0 |
| scene 2000 heavy, moving a quarter, resolution 50%, see-through, shadows, 8 lights (scene avg 22.8: collect 6.7, sort+groups 2.6, rest 13.5, snapshot 4.0; 404 draws, 2044 gl calls; 368 scene frames in 15 s) | Redmi 9C | beta13 | 16.0 / 16 | 0.6% | n/a | 36 | 94 | 36%, 31.9 °C, heat 0 |

## Plugin game on the Redmi 9C (beta 20, first reading)

The first real game used as the yardstick: a heavy Lua open-world game plugin (3D, `kb.physics`, streamed world tiles). These numbers
come from one Diagnostics report taken after about 20 minutes of the same keyboard process, in which three versions of the plugin were
loaded one after the other. The counters therefore mix those runs and include the world loads; read them as a first reading, not
as a clean baseline.

| Number | Value (Redmi 9C, Android 10, 12.1.0beta20, charging at 22%, 33.4 °C, heat 0) |
|---|---|
| Frames | avg 17.0 ms, p95 16 ms, slow (over 32 ms) 3.0% |
| Slow frames by cause (719) | plugin call 80%, GL pass 14%, UI thread 72%, none 2% (a frame can have several) |
| Key handling | avg 2.1 ms, p95 4.2 ms, max 12.4 ms (37 presses) |
| Press to next frame | avg 31.3 ms, p95 43 ms, max 103 ms |
| Lua host calls | 117031 calls, 41666 ms; `step` (the only host function of that name is `kb.physics.step`) 25149 ms in 10181 calls = 2.5 ms a call; `scene` 6038 ms in 20402 calls; `overlay` 3877 ms in 4100 calls |
| Memory | heap 52 MB, PSS 181 MB, native 108 MB |

What the slow-frame log of the same report shows: while the world loaded, ten calls of 139 to 257 ms (each one `timer` call, the main
thread inside `LuaPluginRuntime.nativeCall`); after the load, the long frames listed had 0 to 1 ms of plugin time. The log keeps only
the 10 longest and 10 newest, so it covers a few minutes of play at most. One Lua garbage-collection line: 52.2 ms in 116 steps, longest
step 7.3 ms, in a 200 ms frame whose plugin time was 0 ms.

**A clean line (to take with beta 21 or later):** force stop the app (Settings, Apps), open the keyboard, open the game, play 5 minutes
without leaving it, then Diagnostics, Share report, so the counters hold one run of one plugin version. Do it on both phones when the
second one is available. The new lines "Plugin screens" and "GL drawing thread priority" are in the same report.

## A heavy 3D scene on the Redmi 9C (beta 21)

A boss fight in a plugin game, switch "Higher priority for the GL drawing thread" on (the thread was raised from 0 to -4). The counters cover
about 3.5 minutes of frames and mix roaming with the fight, so they are rough. The slow-frame log (10 longest, 10 newest) holds only the fight.

| What | Value |
|---|---|
| Frames | avg 37.3 ms, p95 116 ms, slow (over 32 ms) 9.7% |
| Slow frames by cause (571) | UI thread 84%, GL pass 50%, plugin call 30%, none 5% (a frame can have several) |
| Logged slow frames (100 to 133 ms) | plugin 1 to 11 ms, GL pass 32 to 55 ms, UI frame swap 83 to 142 ms |
| Lua host calls | 18241 calls, 7499 ms; `step` 3679 ms in 1156 calls = 3.2 ms a call |
| Memory | heap 41 MB, PSS 191 MB, native 111 MB |

The same game while roaming and loading (beta 20 and 21 reports) had 80% to 90% of its slow frames in plugin calls and 6% to 14% in GL passes. In the fight the split flips: the GPU is the limit.

**A repeatable line (to take with beta 22 or later):** the heaviest scene of the game, the same route for about one minute each time. Run it once with
both new scene switches off, then with "Fast sun shadows in 3D scenes", then with "Four lights at most in 3D scenes", then with both on. Close and open the
keyboard after changing a switch. Compare the frame lines, the GL pass and the swap time in the slow-frame lines, and the resolution shown there.

## The same fight with beta 22's two scene switches (Redmi 9C)

Four runs of the same game fight, about 1 minute each, one report each. The report line `3D scene shader:` shows what was on.

| Run | Shadows | Lights | Resolution | Frames | Slow | Slow frames by cause (plugin / GL / UI) | In logged slow frames |
|---|---|---|---|---|---|---|---|
| 1 | nine reads | 8 | 50% | avg 29.3 ms, p95 66 ms | 11.8% | 23% / 46% / 88% | GL pass 27 to 35 ms, swap 71 to 100 ms |
| 2 | one read | 8 | 50% | avg 26.2 ms, p95 66 ms | 15.1% | 38% / 44% / 88% | GL pass 30 to 36 ms, swap 61 to 96 ms |
| 3 | nine reads | 4 | 70% | avg 26.0 ms, p95 66 ms | 15.6% | 22% / 61% / 89% | GL pass 22 to 38 ms, swap 64 to 105 ms |
| 4 | one read | 4 | 70% | avg 29.3 ms, p95 83 ms | 13.9% | 26% / 54% / 89% | GL pass 19 to 36 ms, swap 55 to 103 ms |

No switch changed the frames beyond the noise between runs, and the GL pass stayed near 30 ms at 50% and at 70% resolution. The cost is not the pixel shading
(shadows, lights, resolution). Left: the TextureView copy in the keyboard window, and the amount of geometry. The runs were taken at 13% to 14% battery, charging.

**A repeatable line (to take with beta 23 or later):** the same fight and route, once with "GL layers on a SurfaceView (test)" off and once on (close and open the keyboard
after changing it). Compare the frame lines and the swap time in the slow-frame lines. The `GL layer view:` line says which view the run used.

## Beta 23: the SurfaceView switch inside the keyboard window (Redmi 9C)

With "GL layers on a SurfaceView (test)" on, the 3D world did not show in the game: the app behind the keyboard showed through, and only the HUD (minimap, skill buttons, quest text) was drawn, because that is normal keyboard drawing. A SurfaceView does not layer correctly inside an input-method window, so no frame comparison was possible. Beta 24 moves full-screen games to an Activity of their own, where a SurfaceView layers properly.

**A repeatable line (to take with beta 24 or later):** the same fight and route, with "Full-screen games in their own screen (test)" off and on, then on together with the SurfaceView switch. The `Game screen:` and `GL layer view:` lines say what each run used.

## Beta 24: full-screen game in its own Activity (Redmi 9C)

Jade Peaks, about 3.5 minutes of play, "Full-screen games in their own screen" on together with "GL layers on a SurfaceView" on (`Game screen: own Activity`, `GL layer view: SurfaceView`), phone charging at 3%:

| | Beta 22, keyboard window, golem fight | Beta 24, own Activity |
|---|---|---|
| Frames | avg 26-37 ms, p95 66-116 ms | avg 16.5 ms, p95 16 ms |
| Slow frames (over 32 ms) | 10-16% | 2.5% |
| GL pass in slow frames | about 50% | 3% |
| UI thread in slow frames | about 84% | 60% |

Caveats: the run is not known to include the golem fight, and both switches were on, so the share of each is not known. The remaining slow frames are the world loading (plugin timers of 130-460 ms, a file check on the main thread in `GlTextureFiles.register`) and plugin script time (plugin call over 10 ms in 50% of the slow frames; `ART_SPIRITS0` 15% and `terrainY` 9% of the sampled Lua time). Closing the game made the main thread wait about 300 ms in `GlRenderer.shutdown` (fixed in beta 25).

**Faults seen:** controls and world markers laid out for the wrong shape, because `kb.keyboardSize()` still measured the keyboard window (fixed in beta 25).

**To take next:** the same golem fight with the Activity switch on and the SurfaceView switch off, then both on, to split the two gains.

## Beta 25: game Activity with the right screen size (Redmi 9C)

Jade Peaks in its own Activity with the SurfaceView switch on (`Game screen: own Activity, canvas 772 x 360 dp`, `GL layer view: SurfaceView`), resolution locked at 100% by the author, battery 89%, 32.6 °C, heat level 0:

| | Beta 24, own Activity | Beta 25, own Activity, 100% locked |
|---|---|---|
| Frames | avg 16.5 ms, p95 16 ms | avg 17.1 ms, p95 16 ms |
| Slow frames (over 32 ms) | 2.5% | 5.4% (191 slow frames) |
| GL pass 20 ms or more, in slow frames | 3% | 14% |
| UI thread 20 ms or more, in slow frames | 60% | 57% |
| Plugin call 10 ms or more, in slow frames | 50% | 90% |

The controls and the Gate of Stars marker were right (confirmed by the author). The slowest GL draws (32-80 ms) were logged at 100% resolution. The two runs differ in more than the beta (the resolution was locked in this one; whether it was auto in beta 24 is not recorded), so the table does not show that beta 25 is slower.

The close no longer waits in `GlRenderer.shutdown`, but the close still shows a 383 ms frame, inside a system call, and the launch a 183 ms frame. The reason is not known (a guess is the screen rotation of the Activity); not tested.

**To take next (beta 26):** the same route with the resolution on auto, with "Start GL layers at the last resolution that held" on, then with "Smooth resolution scaling (test)" on and off.

## Beta 26 (Redmi 9C, benchmark game in its own Activity, smooth resolution scaling on, sharpening on, auto resolution)

About 3.5 minutes. Frames: avg 16.8 ms, p95 16 ms, slow (over 32 ms) 3.4% (213 slow frames). Slow frames by cause: plugin call 10 ms or more 87%, UI thread 51%, GL pass 9%. The slowest logged GL draws were 8 to 23 ms at 50% resolution (beta 25 at 100%: 32 to 80 ms). Lua host calls: 32,935 calls, 11,592 ms, of which the physics step 6,927 ms in 3,121 calls (about 2.2 ms a call).

The author sees no blur at the resolution steps with smooth scaling on. Not a controlled comparison: no run with smooth scaling off, and the first run starts at step 0 by design, so the remembered start step is not tested yet.

The game Activity opened with the main thread stuck 239, 335 and 313 ms in a system (Binder) call inside `GameActivity.onCreate`; the close frame was 266 ms with 115 ms in a Binder call (beta 25: 383 ms). `configChanges` is already declared on the Activity, so it is not rebuilt on rotation. Which call it is is not known; beta 27 times the parts of `onCreate` and adds a test switch that skips the screen turn.

**To take next (beta 27):** open the game once normally and send the `Game screen:` line (the new `open:` part); then once with "Game screen: do not turn the screen (test)" on and compare the two `onCreate` times. Separately, the same route with "Skip and sort objects in every 3D scene (test)" on and off, in a game with a real 3D scene.

## Beta 27 (Redmi 9C, benchmark game in its own Activity, smooth scaling on, turn skipped by the test switch)

Frames: avg 16.2 ms, p95 16 ms, slow (over 32 ms) 2.4% (183 slow frames). Slow frames by cause: plugin call 78%, UI thread 50%, GL pass 7%. Lua host calls: 18,023 calls, 6,703 ms, of which the physics step 3,974 ms in 1,500 calls (about 2.6 ms a call, longest 32.7 ms), scene 1,033 ms in 3,424 calls, overlay 651 ms in 684 calls (parse 216 ms, publish 161 ms). Heap 31 MB, PSS 118 MB. Not a controlled comparison with beta 26 (other route, a second game opened in the same run).

`Game screen: ... open: start to onCreate 72 ms, onCreate 16 ms, of which turning the screen 0 ms (turn skipped by the test switch)`, canvas 360 x 772 dp. In beta 26 the main thread sat 239, 335 and 313 ms in a system call inside `onCreate`; with the turn skipped the whole `onCreate` is 16 ms and the slowest frames around the open are 83 and 50 ms (beta 26: 183 ms at launch). One run, and there is no run with the turn on and the new timing, so the turn being the stall is likely but not proven.

The four slowest frames of the run (185 to 270 ms) are plugin `timer` calls during the world load, while the Lua heap grows from 11 to 68 MB. None during play. Not traced.

**To take next (beta 28):** the same route again; the `Game screen:` line should now show the real `turning the screen` time for a game that asks for a turn, and 0 ms for a game with `"orientation": "any"`.

## Beta 28 (Redmi 9C, benchmark game in its own Activity, smooth scaling on, remembered start at step 10, x0.48)

Frames: avg 16.6 ms, p95 16 ms, slow (over 32 ms) 1.9% (535 slow frames). Slow frames by cause: UI thread 70%, plugin call 42%, GL pass 20%, none of these 7%. Key handling avg 1.7 ms, p95 2.5 ms (256 presses). Lua host calls: 46,634 calls, 20,282 ms, of which scene 7,292 ms in 13,858 calls, the physics step 6,949 ms in 2,521 calls (about 2.8 ms a call, longest 22.8 ms), overlay 3,137 ms in 3,038 calls (parse 1,070 ms, publish 764 ms). Heap 52 MB, PSS 181 MB, native 115 MB. GL thread priority raised 0 to -4.

`Game screen: ... open: start to onCreate 425 ms, onCreate 269 ms, of which turning the screen 261 ms`, canvas 772 x 360 dp. The turn is the whole `onCreate` cost, as the beta 27 run suggested (16 ms with the turn skipped). Closing a game: a 317 ms main-thread stall in a system call, and 250 to 680 ms frames in text layout and system calls while the keyboard came back.

The logged slow frames from a heavy stretch show a UI swap of 46 to 98 ms with GL draws of 13 to 31 ms at 50 to 56% resolution. Plugin timer calls of 335 to 446 ms during the world load (`addMesh` 170 ms and 102 ms, a 70 ms `background` call). Lua memory 61 to 74 MB.

**To take next (beta 29):** the same route and the same heavy stretch, with the old-way switch off and then on, and the `Game screen:` line each time.

**To take next (beta 30):** open the game once and close it, then send the report. The `open:` part should show a small `onCreate` and the class that set the direction. The new `close:` part says where the close stall is.

## Beta 30 (Redmi 9C, benchmark game in its own Activity, landscape class with the direction in the manifest, smooth scaling on)

Frames: avg 17.2 ms, p95 16 ms, slow (over 32 ms) 7.3% (479 slow frames). Slow frames by cause: UI thread 65%, plugin call 38%, GL pass 4%, none of these 12%. Key handling avg 2.4 ms, p95 6.1 ms, max 55.4 ms (138 presses). Press to next frame avg 41.3 ms, p95 74 ms, max 427 ms. Suggestions avg 24.8 ms, p95 58.7 ms, max 427.3 ms. Lua host calls: 22,532 calls, 8,938 ms, of which the physics step 5,277 ms in 1,996 calls (about 2.6 ms a call), overlay 854 ms, scene 739 ms. Heap 46 MB, PSS 166 MB, native 110 MB. Not a controlled comparison with beta 28 (one run, and it was the first game open of a fresh process; the beta 28 number came from a later open).

`Game screen: ... open: start to onCreate 923 ms, onCreate 45 ms, screen direction from the Activity class (landscape)`, `close: finish() took 13 ms, Activity gone 446 ms after it, longest gap between 15 frames after that 49 ms`. The wait inside `onCreate` is gone (beta 28: 269 ms), but the screen turn is not: Android does it before `onCreate` now, and the time from the launch to `onCreate` is 923 ms (beta 28: 425 ms). The log shows a 516 ms frame with the main thread 436 ms in `onConfigurationChanged` and a 678 ms frame with 275 ms in a Binder call, which fit the turn in time; not proven.

The close: the 366 ms close frame held a 220 ms Binder call and a 69 ms wait for the GL thread to let go of the surface. The old timer started when the Activity was gone, so it did not see either.

The world load still shows `PhysicsNative.create` stuck 299 ms and `addMesh` 267 ms on the script thread. The first frame of the game had a GL draw of 148 ms, 133 ms of it in the 3D scene (not known whether shader work).

**To take next (beta 31):** open a landscape game, close it with the cross, open it again, close it again, then send the report. Read `Game screen: ... close:` (the steps of the close with their time), the `Close stall:` lines, `Shader programs built` and `Physics:`. Then once more with "Landscape games: turn the picture, not the screen (test)" on, and say whether the picture shows, is upright when the phone is held sideways and takes touches in the right place.

## Beta 31 (Redmi 9C, benchmark game in its own Activity)

Switch off (screen turned by Android): frames avg 16.6 ms, p95 16 ms, 5.0% slow (161 slow frames, plugin call 94%). `Game screen: ... open: start to onCreate 993 ms, onCreate 8 ms`, close: Activity destroyed +408 ms with a 185 ms main-thread wait in `activityPaused`. `Physics:` create 1 ms on the script thread (beta 30: 299 ms). Shader builds on the first run after install: GL layer 1142 ms, 3D scene 255 ms and 155 ms.

"Turn the picture, not the screen" on (TextureView): start to onCreate 148 ms, frames avg 17.9 ms, p95 33 ms, 13.1% slow, close +902 ms. Shader builds after a restart: 15, 3 and 4 ms.

**To take next (beta 32):** switch on "Landscape games: turn the picture in the GL pass", open and close the game twice, send the report. Say whether the picture is upright, not mirrored, and whether touches land right.

## Beta 32 (Redmi 9C, Jade Peaks, first run after the install, GL-pass switch on)

`GL layer view: SurfaceView, frame turned 90 degrees in the last GL pass (surface 720x1600, frame 1600x720)`, resolution started at step 10 (x0.48). `Game screen: ... open: start to onCreate 269 ms, onCreate 10 ms`; close: finish 8 ms, onPause +19, GL surface wait 37 ms, onStop +999, 144 frames in 2.5 s, longest gap 98 ms. Frames over the whole run: avg 18.8 ms, p95 33 ms, 10.5% slow (UI thread 89%, plugin call 35%, GL pass 0%). Shader builds: GL layer 1159 ms, 3D scene 283 and 157 ms (first run). Jit thread pool 8.2 s in the wait. Open and close looked smooth, controls fine.

**To take next (beta 33):** open and close a landscape game twice without reinstalling, send the report, and read the second open (`Shader programs built`, `Game screen: ... open:`, frame line). Say whether the PocketLight button and page look right.

## Beta 33 (Redmi 9C, Jade Peaks, report sent after a kill test)

The kill test is done: the phone was pushed out of memory with the game screen open. The report shows `App process ended with a plugin screen open: 1 time(s)`, `alpine.quest.lua (fullscreen (own Activity))`, PSS 97 MB at the last check, no memory warning before the end and no crash. The "keyboard was running" marker was found at the next start. Android sent no `onTrimMemory` before the process ended.

The report was made after the restart, so `Plugin screens (this run)` is empty and the second-open lines (`Game screen:`, `Shader programs built`, `Physics:`) have no data. Cold start 6416 ms, of which 4840 ms before Android asked for the keyboard; `Keyboard ready` 76 ms. Frames avg 23.7 ms, p95 16 ms, 4.9% slow (3 slow frames).

Slow-frame log: world load timers of `alpine.quest.lua` took 212 ms and 421 ms on the main thread (in `LuaPluginRuntime.nativeCall`), with 20 to 70 ms timers before them; Lua memory 59 to 69 MB, Lua GC 40 ms in 75 steps in the 433 ms frame. The Lua profile shows `peakH` at 96% of the sampled time (terrain height). The 983 ms and 333 ms measure stalls (16:57) came right after the install, and the 383 ms measure stall (17:14:58) came during the memory test (`collectComponentCallbacks` in the stack), so neither is read as a game-close stall. `Updater.checkApk` stood 332 ms on the main thread (16:55); fixed in beta 34.

**To take next (beta 35):** open a landscape game, close it, open it again, close it again, with no restart, no reinstall and no memory test in between. Send the report right after the second close.

## Phase 1 baseline: beta 38 (Redmi 9C, Android 10, safe mode off, Jade Peaks, about 200 s open)

The number to compare every Phase 1 step with. Use the `Play only` line (the first 30 s of each open are skipped).

- Play only: 10,353 frames in 167.7 s, avg 16.2 ms, p95 16 ms, 0.8% over 32 ms, 11 frames over 50 ms, none over 100 ms, longest 83 ms.
- Whole session: frames avg 16.8 ms, p95 16 ms, 2.0% over 32 ms. Slow frames by cause (119): plugin call 94%, GL pass 11%, UI thread 66%.
- Lua host calls: 58,081 calls, 17,557 ms; most in step (10,300 ms in 5,164 calls), overlay 1,947 ms, scene 1,941 ms.
- Memory: heap 50 MB, PSS 185 MB, native 116 MB, Lua 71 to 84 MB.
- Shader builds: GL layer 1,013 ms, 3D scene 225 ms, 3D scene instanced 141 ms.
- Physics: the 22,801-vertex mesh converted in native code, `addMesh` reading 4 ms and native call 7 ms in total.
- Game screen: opens in 176 ms to `onCreate` (13 ms inside), the picture is turned in the GL pass, close takes about 1 s until the Activity is gone.
- Caveats: one run; 168 s counted, not 5 minutes; loading is judged separately (Lua timer frames of 233 and 200 ms about 18 to 19 s in, a 716 ms keyboard stall before the game opens, a first GL layer shader build of about 1 s).
- Beta 39 adds the `Lua collector` lines to the report, so the collector's time is not in this baseline; take a beta 39 run with the switch off as the collector baseline.
