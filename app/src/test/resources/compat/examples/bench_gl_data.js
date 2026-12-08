/* @plugin
{
  "id": "bench.gldata",
  "name": "Benchmark: GL data feed",
  "version": "1.0",
  "description": "A repeatable test for the GL data feed: a row of coloured bars read from the float texture iData, with the built-ins read from the KbBuiltins block. The script changes a share of the numbers every frame. Run it before and after an update and compare the saved lines in Diagnostics → Share report.",
  "icon": "📊",
  "scriptEngine": "quickjs",
  "config": [
    { "id": "bars", "title": "Bars (4 numbers each)", "type": "slider", "min": 256, "max": 8192, "step": 256, "default": 2048 },
    { "id": "share", "title": "Share of the numbers that change each frame (%)", "type": "slider", "min": 5, "max": 100, "step": 5, "default": 25 },
    { "id": "seconds", "title": "Test length (seconds)", "type": "slider", "min": 10, "max": 60, "step": 5, "default": 20 },
    { "id": "run", "title": "Run the test when the keyboard opens", "type": "toggle", "default": false }
  ]
}
*/

// How to use it (needs 12.1.0 alpha 18 or newer, and a phone with OpenGL ES 3.0):
//   1. Diagnostics → turn on "Collect timings".
//   2. Here: pick the number of bars and the share that changes, and turn "Run the test" on.
//   3. Close the keyboard and open it again. The bars move for the chosen time, then a message says the line was saved.
//   4. Turn "Run the test" off, change the numbers, repeat, then Diagnostics → Share report.
// What it shows: with "GL data feed" on, only the rows of iData that changed go to the GPU (a share of 25% that sits in the first
// quarter of the list is one quarter of the rows), and the built-ins cost one upload. With the switch off the bars stay empty.
// The script's own cost (turning thousands of numbers into text and back) is in the "plugin call" part of the report's slow frame causes.

var LAYER = "benchdata";
var timer = null;
var endTimer = null;
var finished = false;
var running = false;

var FRAG = [
  "#version 300 es",
  "precision mediump float;",
  "in vec2 vUv;",
  "out vec4 fragColor;",
  "layout(std140) uniform KbBuiltins {",
  "  float iTime;",
  "  vec3 iResolution;",
  "};",
  "uniform sampler2D iData;",
  "uniform vec2 iDataSize;",
  "uniform float uBars;",
  "void main() {",
  "  float x = vUv.x * uBars;",
  "  int i = int(floor(x));",
  "  vec4 d = texelFetch(iData, ivec2(i % int(iDataSize.x), i / int(iDataSize.x)), 0);",
  "  float bar = step(vUv.y, d.x) * step(0.1, fract(x));",
  "  vec3 col = 0.55 + 0.45 * cos(vec3(0.0, 2.1, 4.2) + d.y * 6.2832 + iTime);",
  "  fragColor = vec4(col * bar, bar);",
  "}"
].join("\n");

function stop() {
  if (timer) { clearInterval(timer); timer = null; }
  if (endTimer) { clearTimeout(endTimer); endTimer = null; }
  if (running) { running = false; kb.bench("cancel"); }
}

function numbers(bars, tick, share) {
  var n = bars * 4;
  var a = new Array(n);
  var changing = Math.max(4, Math.floor(n * share / 100));
  for (var i = 0; i < n; i++) {
    var k = i >> 2;
    var c = i & 3;
    var v = c === 0 ? 0.2 + 0.7 * Math.abs(Math.sin(k * 0.013)) : (c === 1 ? (k % 97) / 97 : 0);
    // the first `changing` numbers move with the frame, the rest stay as they are
    if (i < changing) v = c === 0 ? 0.2 + 0.7 * Math.abs(Math.sin(k * 0.013 + tick * 0.05)) : (c === 1 ? ((k + tick) % 97) / 97 : 0);
    a[i] = v;
  }
  return a;
}

function start(allowMeasure) {
  var c = kb.config();
  var bars = Math.max(256, Math.min(8192, c.bars || 2048));
  var share = Math.max(5, Math.min(100, c.share || 25));
  var secs = Math.max(5, Math.min(120, c.seconds || 20));
  stop();
  if (!kb.supports("glData")) { kb.toast("This keyboard version has no GL data feed"); return; }
  var measure = allowMeasure === true && c.run === true && !finished && kb.supports("bench");
  kb.overlay([{
    type: "gl", id: LAYER, frag: FRAG, fps: 30, scale: 0.75,
    uniforms: { uBars: bars, iData: numbers(bars, 0, share) }
  }]);
  if (!measure) return;

  var err = kb.bench("begin", "gl data feed", bars * 4);
  if (err) { kb.toast(String(err)); return; }
  running = true;
  var tick = 0;
  timer = setInterval(function () {
    tick++;
    kb.glUniforms(LAYER, { iData: numbers(bars, tick, share) });
  }, 33);
  endTimer = setTimeout(function () {
    if (timer) { clearInterval(timer); timer = null; }
    running = false;
    finished = true;
    var line = kb.bench("end", share + "% of the numbers change each frame");
    kb.toast(line ? "Benchmark saved. Turn the test off, or pick other numbers." : "Benchmark did not finish");
  }, secs * 1000);
}

setTimeout(function () { start(false); }, 600);
kb.on("show", function () { start(true); });
kb.on("hide", stop);
kb.on("option", function () { finished = false; start(false); });
