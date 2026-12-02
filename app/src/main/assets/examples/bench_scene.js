/* @plugin
{
  "id": "bench.scene",
  "name": "Benchmark: 3D scene",
  "version": "1.0",
  "description": "A repeatable test for the 3D scene: a grid of lit cubes, a quarter of them turning every frame, and the camera orbiting. Run it once per object count (100, 500, 2000) before and after an update, and compare the saved lines in Diagnostics → Share report.",
  "icon": "📏",
  "scriptEngine": "quickjs",
  "config": [
    { "id": "objects", "title": "Objects", "type": "slider", "min": 100, "max": 2000, "step": 100, "default": 500 },
    { "id": "seconds", "title": "Test length (seconds)", "type": "slider", "min": 10, "max": 60, "step": 5, "default": 20 },
    { "id": "run", "title": "Run the test when the keyboard opens", "type": "toggle", "default": false }
  ]
}
*/

// How to use it (needs 12.1.0 alpha 15 or newer):
//   1. Diagnostics → turn on "Collect timings".
//   2. Here: pick the number of objects (100, 500 or 2000) and turn "Run the test" on.
//   3. Close the keyboard and open it again. The scene plays for the chosen time, then a message says the line was saved.
//   4. Turn "Run the test" off, repeat for the other counts, then Diagnostics → Share report.
// The built-in scene holds up to 2048 objects since alpha 17 (256 before, and still 256 with "Instanced 3D drawing" off or on a phone
// without OpenGL ES 3.0). A run draws what fits and sends all of the changes every frame. The saved line says how many were drawn.
// The same numbers of objects and the same movements are used on every run, so lines can be compared.

var LAYER = "bench";
var timer = null;
var endTimer = null;
var finished = false;   // one run per switch-on: the next opening of the keyboard does not start it again
var running = false;

function cols(n) { return Math.ceil(Math.sqrt(n)); }

function objectList(n) {
  var c = cols(n);
  var list = [{ id: "floor", model: "plane", scale: [c * 1.2 + 4, 1, c * 1.2 + 4], material: { color: "#2a2f3a", specular: 0.1 } }];
  var half = (c - 1) * 0.6;
  for (var i = 0; i < n; i++) {
    var x = (i % c) * 1.2 - half;
    var z = Math.floor(i / c) * 1.2 - half;
    list.push({
      id: "o" + i, model: "cube", pos: [x, 0.3, z], scale: [0.6, 0.6, 0.6],
      material: { color: (i % 3 === 0) ? "#00e5ff" : ((i % 3 === 1) ? "#ff3d7f" : "#b6ff3d"), specular: 0.4, shininess: 32 }
    });
  }
  return list;
}

function describe(n) {
  var c = cols(n);
  var d = c * 1.2 + 3;
  return {
    camera: { pos: [0, d * 0.55, d], target: [0, 0, 0], fov: 55 },
    ambient: "#2a2e40",
    lights: [
      { type: "sun", dir: [-0.4, -1, -0.3], color: "#fff4e0", intensity: 0.8 },
      { type: "point", pos: [0, 3, 0], color: "#ff6a3d", intensity: 2.5, range: 12 }
    ],
    objects: objectList(n)
  };
}

function stop() {
  if (timer) { clearInterval(timer); timer = null; }
  if (endTimer) { clearTimeout(endTimer); endTimer = null; }
  if (running) { running = false; kb.bench("cancel"); }
}

// allowMeasure: only a real opening of the keyboard starts a measured run (a change of an option while Settings is open does not)
function start(allowMeasure) {
  var c = kb.config();
  var n = Math.max(1, Math.min(2000, c.objects || 500));
  var secs = Math.max(5, Math.min(120, c.seconds || 20));
  stop();
  if (!kb.supports("scene3d")) { kb.toast("This keyboard version has no 3D scenes"); return; }
  var measure = allowMeasure === true && c.run === true && !finished && kb.supports("bench");
  kb.overlay([{ type: "gl", id: LAYER, fps: 30, scale: 0.75, scene: describe(n) }]);
  if (!measure) return;

  var err = kb.bench("begin", "scene", n);
  if (err) { kb.toast(String(err)); return; }
  running = true;
  var angle = 0;
  var tick = 0;
  var dist = cols(n) * 1.2 + 3;
  timer = setInterval(function () {
    angle += 0.02;
    tick++;
    var patch = {};
    // every fourth object turns: n / 4 changes cross from the script to the keyboard in each frame
    for (var i = tick % 4; i < n; i += 4) patch["o" + i] = { rot: [0, (angle * 60 + i * 7) % 360, 0] };
    kb.scene(LAYER, {
      camera: { pos: [Math.sin(angle) * dist, dist * 0.55, Math.cos(angle) * dist] },
      objects: patch
    });
  }, 33);
  endTimer = setTimeout(function () {
    if (timer) { clearInterval(timer); timer = null; }
    running = false;
    finished = true;
    var line = kb.bench("end", "moving a quarter of the objects each frame");
    kb.toast(line ? "Benchmark saved. Turn the test off, or pick another object count." : "Benchmark did not finish");
  }, secs * 1000);
}

setTimeout(function () { start(false); }, 600);
kb.on("show", function () { start(true); });
kb.on("hide", stop);
kb.on("option", function () { finished = false; start(false); });
