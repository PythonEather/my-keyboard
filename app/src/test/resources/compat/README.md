# Compatibility set (PocketLight Phase 3, beta 54)

Frozen copies of what the app shipped at beta 53, plus map and entity files written the way `PLUGINS.md` showed them
before the `engine` and `version` numbers existed. The tests in `PluginCompatTest` and `WorldCompatTest` load every file here
with the app's own parser. If an update makes one of them stop loading, the test fails.

Rules:

- Never edit a file here to make a test pass. A file that stops loading means an update broke an old plugin: fix the app, or
  (for a deliberate break) wait for engine 2 (see `docs/POCKETLIGHT.md`).
- Add files, do not replace them. When a plugin that real people use turns up, copy it in as it is.
- `plugins/` and `examples/` are copies of `app/src/main/assets/plugins` and `.../examples` at beta 53. `world/` has no `version` and no `engine` on purpose.
