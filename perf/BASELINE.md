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

The 500 and 2000 object runs draw only the first 256 objects (the scene limit) but send every change, so the line says "256 drawn,
the limit". After alpha 17 raises the limit, the same runs draw all of them, and the lines of the two versions can be compared.

## Start wait (alpha 16)

The cold start has a long wait between the end of onCreate and Android's first request for the keyboard view (12 s, 2.3 s, 24 s and
33 s in four reports). To see what happens in it:

1. Diagnostics: turn on **Collect timings**.
2. Restart the keyboard process (Settings, Apps, Expressive Keyboard Pro, Force stop), then open the keyboard in any app.
3. Wait for the first keyboard. Diagnostics, **Share report**. Send the block "Start wait probe". Do it three times, because the
   wait changes from start to start.

## Table

| Run | Phone | Version | Frame avg / p95 (ms) | Slow frames | Key handling avg (ms) | Java gc runs | PSS (MB) | Battery / heat (start to end) |
|---|---|---|---|---|---|---|---|---|
| scene 100 | second phone | | | | | | | |
| scene 500 | second phone | | | | | | | |
| scene 2000 | second phone | | | | | | | |
| typing burst | second phone | | | | | | | |
| scene 100 | Redmi 9C | | | | | | | |
| scene 500 | Redmi 9C | | | | | | | |
| scene 2000 | Redmi 9C | | | | | | | |
| typing burst | Redmi 9C | | | | | | | |

Rules for reading a new line against the baseline: a step is not done if the average frame time, the 95th percentile or the
Java collection count gets worse than the baseline by more than about 10% on either phone.
