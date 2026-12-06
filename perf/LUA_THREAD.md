# Lua on its own thread (12.1.0 beta 20, read from the code, nothing built)

**Why.** A Lua plugin runs on the keyboard's main thread. In the beta 19 report of a heavy Lua game plugin (Redmi 9C) the slow-frame log
shows ten stalls of 210 to 480 ms while the world loads, each with the main thread inside `LuaPluginRuntime.nativeCall` from a
`timer` call, and frame calls of 33 to 150 ms while playing. The screen and the keys wait for the script, because both are the same
thread.

**What beta 20 does about it.** `kb.slice`, `kb.pause`, `kb.over`, `kb.clock` (see PLUGINS.md): the plugin cuts its own long jobs into
pieces. This works on every phone and needs no change to how scripts run. It cannot help a plugin that does not use it, and it
cannot cut a single step that is long by itself.

**Why the thread move is not in beta 20.** Read from `ScriptEngine.kt` and `LuaPluginRuntime.kt` at beta 19:

1. Every script call goes through `ScriptHost.exec` (21 call sites) and runs on the main thread: events, timers, button taps, panel
   `render()`, text callbacks, the `frame` event.
2. Some of those calls need the answer at once. `emit("key")` returns a replaced letter or `false` (cancel); a panel's `render()`
   returns the UI nodes; `emit("suggest")` returns words. A script on another thread would make these wait for it, so they cannot
   move without a rule for what the keyboard does when the script is busy.
3. The script's keyboard functions (172 `def(...)` entries) are called from inside the script, so they would then run on the
   script thread. Many are fine (`kb.scene` has its own lock; `kb.haptic` has its own thread since beta 19), but `commit`,
   `delete`, `setSelection` and the others that reach the typing app, and the ones that change `Mod` state (`timers`, `handlers`,
   `buttons`, `panels`, plain `HashMap`s), assume one thread. Each of the 172 has to be sorted: safe as is, must run on the main
   thread, or must lock.
4. One Lua state is not thread safe. Two threads inside it crash the app, so a lock around every call into it is needed, and a
   keyboard function that waits for the main thread while the main thread waits for that lock is a deadlock.
5. The Kotlin cannot be built where this was written, so a change of this size would go to the phone untested.

**A way to do it in steps (not started).**

1. A switch, off by default: "Run Lua timers and frames on their own thread (experimental)", so one tap goes back to beta 20.
2. A `HandlerThread` for the plugin, one lock around the Lua state. Only `timer` and `frame` calls go to the thread. They return
   nothing the keyboard waits for. Everything else stays on the main thread and takes the lock; if a timer is running it waits
   at most as long as that timer (never worse than today).
3. Every keyboard function a script calls from the thread goes through one gate: a list of the ones that are safe, and every other
   one posts to the main thread and waits for the answer with a time limit (an error to the script, never a hang).
4. The `frame` event is dropped, not queued, when the thread is still busy with the last one.
5. Measure on the Redmi 9C with the same game before and after: the slow-frame log should show the `timer` and `frame` stalls
   moving off the main thread, and the "UI thread 20 ms or more" share should fall.

Decide after the beta 20 run whether the pieces alone are enough. If a game with `kb.slice` still drops frames in its own frame
call, step 1 to 5 is the next job.
