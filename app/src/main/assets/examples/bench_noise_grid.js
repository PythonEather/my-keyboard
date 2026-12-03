/* @plugin
{
  "id": "bench.noisegrid",
  "name": "Benchmark: noise grid",
  "version": "1.0",
  "description": "A repeatable test for kb.noiseGrid (12.1.0 alpha 27): it makes the same grid of fractal noise with the JavaScript code that is in PLUGINS.md and with one call of kb.noiseGrid, compares the numbers and shows how long each took.",
  "icon": "🌄",
  "scriptEngine": "quickjs",
  "config": [
    { "id": "side", "title": "Grid side (points = side x side)", "type": "slider", "min": 20, "max": 140, "step": 10, "default": 70 },
    { "id": "rounds", "title": "Rounds", "type": "slider", "min": 5, "max": 50, "step": 5, "default": 10 },
    { "id": "run", "title": "Run the noise test", "type": "button" }
  ]
}
*/

// How to use it (needs 12.1.0 alpha 27 or newer; with "Collect timings" on, the result is also saved as a line in Diagnostics -> Share report):
//   1. Pick the size of the grid and press "Run the noise test". Each round makes the grid in JavaScript, then with one kb.noiseGrid call,
//      one round per timer tick so the time limit of a script call is never reached.
//   2. The toast shows the time of one round for each way and whether the numbers were the same (they must be).
//   3. Diagnostics -> Performance (alpha): turn "Native noise functions" off, close the keyboard, open it, run again: the test then
//      says that kb.noiseGrid is not available.

// the JavaScript code of PLUGINS.md (Math.imul keeps the integers at 32 bits, as the Lua "& 0xFFFFFFFF" does)
function ihash(x, z) {
  var h = (Math.imul(x, 374761393) + Math.imul(z, 668265263)) >>> 0;
  h = Math.imul(h ^ (h >>> 13), 1274126177) >>> 0;
  h = (h ^ (h >>> 16)) >>> 0;
  return h / 4294967296;
}
function vnoise(x, z) {
  var xi = Math.floor(x), zi = Math.floor(z);
  var xf = x - xi, zf = z - zi;
  var u = xf * xf * (3 - 2 * xf), v = zf * zf * (3 - 2 * zf);
  var a = ihash(xi, zi), b = ihash(xi + 1, zi), c = ihash(xi, zi + 1), d = ihash(xi + 1, zi + 1);
  return a + (b - a) * u + (c - a) * v + (a - b - c + d) * u * v;
}
function fbm(x, z, oct) {
  var s = 0, a = 0.5, f = 1, n = 0;
  for (var i = 0; i < oct; i++) {
    s = s + a * vnoise(x * f + i * 17.3, z * f + i * 9.1);
    n = n + a; a = a * 0.5; f = f * 2.0;
  }
  return s / n;
}

var OCTAVES = 6, X0 = -25.0, Z0 = 10.0, DX = 0.37, DZ = 0.41;
var running = false;

function run() {
  if (running) return;
  if (!(kb.supports("noiseGrid") && kb.noiseGrid)) {
    kb.toast("kb.noiseGrid is not available (needs 12.1.0 alpha 27 and \"Native noise functions\" on)");
    return;
  }
  var c = kb.config();
  var side = Math.max(20, Math.min(140, c.side || 70));
  var rounds = Math.max(5, Math.min(50, c.rounds || 10));
  var tJs = 0, tGrid = 0, done = 0, same = true;
  running = true;
  var measuring = false;
  if (kb.supports("bench") && kb.bench) {
    var err = kb.bench("begin", "noise grid: " + side + " x " + side + " points", side * side);
    measuring = !err;
  }

  function step() {
    var a = new Array(side * side);
    var t0 = Date.now();
    var k = 0;
    for (var j = 0; j < side; j++) {
      var z = Z0 + j * DZ;
      for (var i = 0; i < side; i++) a[k++] = fbm(X0 + i * DX, z, OCTAVES);
    }
    tJs += Date.now() - t0;
    t0 = Date.now();
    var g = kb.noiseGrid({ kind: "fbm", x: X0, z: Z0, dx: DX, dz: DZ, nx: side, nz: side, octaves: OCTAVES });
    tGrid += Date.now() - t0;
    if (done === 0) {
      if (g.length !== a.length) same = false;
      for (var q = 0; q < a.length && same; q++) if (a[q] !== g[q]) same = false;
    }
    done++;
    if (done < rounds) { setTimeout(step, 5); return; }
    running = false;
    var js = tJs / rounds, gr = tGrid / rounds;
    var message = side * side + " points a round (" + OCTAVES + " octaves): JavaScript " + js.toFixed(1) + " ms, kb.noiseGrid " +
      gr.toFixed(1) + " ms (" + (js / Math.max(gr, 0.001)).toFixed(1) + " times faster), " +
      (same ? "numbers identical" : "NUMBERS DIFFER") + " (average of " + rounds + " rounds)";
    if (measuring) {
      // the note of a report line is cut at 60 characters, so it is a short one
      var line = kb.bench("end", "JS " + js.toFixed(1) + ", grid " + gr.toFixed(1) + " ms, " + rounds + " rounds");
      if (line) message += " (saved in the report)";
    }
    kb.toast(message);
  }
  setTimeout(step, 50);
}

kb.on("option", function (e) { if (e.id === "run") run(); });
