# Performance audit (12.1.0 alpha 15)

Read from the code at alpha 14. Nothing here was changed in alpha 15, and nothing was timed on a phone: each finding says what the
code does and what to measure before touching it. Order inside each part: biggest expected gain first.

## WordPredictor (`WordPredictor.kt`)

What the diagnostic report says today (Redmi 9C, alpha 12): suggestions run on their own thread, average 13 ms, 95% under 27 ms,
longest 56 ms. That does not block typing, so none of this is urgent. The main-thread questions to the typing app
(`wordBeforePrevious`, `updateFieldEmpty`) cost far more than the predictor.

1. **`completions()` walks every word that starts with the typed letters.** It copies each one into a list, looks up its rank in a
   hash map, and sorts the whole list, then keeps the top few. With one or two letters typed this is thousands of words
   (a Russian or English dictionary has many words starting with the same letter). Idea for a later step: keep the best N words per
   one- and two-letter prefix, built when the dictionary loads or from the binary dictionary of alpha 19. Measure first: time
   `completions` per prefix length.
2. **`fuzzyCompletions()` makes hundreds of strings per call.** For a word of n letters it builds the neighbour-key variants,
   swaps, deletions, and one inserted letter at every position for every letter of the alphabet (about n x 30 strings), and does a
   binary search for each. It only runs for words not in the dictionary, so it is a burst, not a constant cost. Idea: limit
   insertions to the last two positions, or check a cheap letter-count filter first.
3. **`nearWords()` calls `similarNear()` once per typed letter per neighbour key** (a handful per letter), each with a new
   string. Same kind of cost as 2, same measure.
4. **Small allocations in the scoring loops.** `uKey(lang, w)` builds `"lang:word"` for every candidate in `userCount()` and
   `userBonus()` (about 20 places), and `prev.trim().lowercase()` is repeated per call. Both create short-lived garbage on the
   suggestion thread. Idea: compute the lower-cased previous word once per `predict()` and look user words up by (language, word)
   without building the joined string.
5. **Fine as it is:** the learned words use sorted maps with a prefix range (`withPrefix`), not a scan; dictionaries are limited to
   3 in memory and are dropped under memory pressure; the edit-distance buffers are reused per thread; a new keypress cancels
   the running prediction (`checkCancelled`).

Before changing any of 1 to 4, compare the suggestions for a fixed list of typed prefixes with `AutocorrectEval` and
`PredictionTest` (they run on a computer).

## Emoji and panel lists (`Emoji.kt`, `Panels.kt`)

1. **Emoji grid:** already built the right way. It is a lazy grid with a key per emoji, the picture sheets of the open and the
   neighbouring categories are decoded ahead (alpha 9), and the search runs off the main thread after a 40 ms pause.
2. **Emoji search is a scan of all emoji** (`EmojiCatalog.search`: every emoji, up to four `contains` checks per search word).
   Results are cached per query, and it runs on a background thread, so it is cheap enough. Nothing to do unless the report shows
   it.
3. **Lists without keys:** the plugin symbol grid and the plugin action grid (`gridItems(pack.items)`, `gridItems(entries)` in
   `Panels.kt`) and the emoji search row (`items(results.size)`) give no key. Compose then identifies items by position, so a
   list that changes redraws more than it must. These lists are short, so the gain is small. Cheap to fix later, low risk.
4. **Clipboard panel:** the two longest frames of the alpha 12 report (350 ms and 266 ms) were on opening the clipboard panel, mostly
   animation and measuring the key grid. This is the one place worth a closer look; the alpha 12 report points at the panel
   opening, not at the list.
5. **APK:** about 15 MB of emoji pictures ship in the APK. Alpha 16 moves the other styles to a download on demand.

## Battery and heat

1. **What already protects the battery:** the GL layer lowers its frame rate and resolution when the phone reports heat
   (`GlThermal`: 60 fps below heat level 2, then 30, 20 and 12 fps at levels 2, 3 and 4 and up), the idle audit reports the
   background work that registered itself and is still running while the keyboard is hidden, and disk writes wait until the keyboard is hidden or the phone is charging (`BackgroundBatch`).
2. **Sensors:** motion sensors are registered at `SENSOR_DELAY_GAME` (about 50 Hz) in `ModEffects.kt`. I did not trace when they
   are released. Idea: add the sensors to the idle audit, so the report shows one that is still on while the keyboard is hidden.
3. **Animations:** `rememberInfiniteTransition` is used in only three places (the layout editor wobble, the onboarding badge, the
   AI chip). Other loops (frame callbacks, timers: about 85 places use `delay`, `postDelayed` or similar) were not checked one by
   one; the idle audit is the tool for them.
4. **What was missing was a number.** From alpha 15 every benchmark run saves the battery level, the battery temperature and the
   heat level at the start and the end, and the report has a "Battery now" line. A drop in battery level over 20 seconds is too
   small to mean much; use the heat numbers and compare between versions on the same phone, not the percentage.

## Physics memory (done in alpha 15)

`kb_physics.cpp` used `TempAllocatorMalloc`, which calls malloc and free for every piece of scratch memory in every step. It now
uses `TempAllocatorImplWithMallocFallback` with a 2 MB block per world. The plain `TempAllocatorImpl` named in the plan **aborts the
whole process** when its block is too small, which in a keyboard would be a crash; the fallback variant asks malloc for what does not
fit, so the worst case is the old speed. The Jolt sources are not touched.
