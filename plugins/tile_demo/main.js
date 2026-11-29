// Streamed tiles (11.2.46): the terrain is not one mesh. Each 32 m tile is built and sent with its own kb.glTile call, one per tick, so no
// call is long, and kb.glTileView tells the keyboard which tiles are near enough to draw. Nothing is resent while the camera moves.

var SET = "terrain", LAYER = "world";
var TILES = 15, CELLS = 8, CELL = 4, SIZE = CELLS * CELL;   // 15 x 15 tiles of 32 m = 480 m
var timers = [], queue = [], cam = { x: 240, z: 240, yaw: 0 }, built = 0;

var V = "attribute vec3 aPos; attribute vec3 aCol; uniform vec3 uCam; uniform vec3 iResolution;\n" +
  "varying vec3 vCol; varying float vD;\n" +
  "void main() {\n" +
  "  vec3 p = vec3(aPos.x - uCam.x, aPos.y - 22.0, aPos.z - uCam.y);\n" +
  "  float c = cos(uCam.z), s = sin(uCam.z);\n" +
  "  vec3 q = vec3(c * p.x + s * p.z, p.y, -s * p.x + c * p.z);\n" +
  "  float asp = iResolution.x / iResolution.y;\n" +
  "  float n = 0.5, f = 500.0;\n" +
  "  gl_Position = vec4(q.x * 1.6 / asp, q.y * 1.6, (q.z * (f + n) - 2.0 * f * n) / (f - n), q.z);\n" +
  "  vCol = aCol; vD = q.z;\n" +
  "}\n";
var F = "precision mediump float; varying vec3 vCol; varying float vD;\n" +
  "void main() { float k = clamp(vD / 450.0, 0.0, 1.0); gl_FragColor = vec4(mix(vCol, vec3(0.62, 0.8, 1.0), k * k), 1.0); }\n";

function height(x, z) {
  return 8 + 5 * Math.sin(x * 0.045) + 4 * Math.cos(z * 0.06) + 2.5 * Math.sin((x + z) * 0.1);
}

function shade(h) {
  var t = Math.max(0, Math.min(1, (h - 0) / 20));
  return [0.18 + 0.5 * t, 0.45 + 0.3 * t - 0.2 * t * t, 0.2 + 0.55 * t * t];
}

function makeTile(tx, tz) {
  var pos = [], col = [], idx = [], x0 = tx * SIZE, z0 = tz * SIZE;
  for (var j = 0; j <= CELLS; j++) {
    for (var i = 0; i <= CELLS; i++) {
      var x = x0 + i * CELL, z = z0 + j * CELL, h = height(x, z), c = shade(h);
      pos.push(x, h, z);
      col.push(c[0], c[1], c[2]);
    }
  }
  var w = CELLS + 1;
  for (var j2 = 0; j2 < CELLS; j2++) {
    for (var i2 = 0; i2 < CELLS; i2++) {
      var a = j2 * w + i2;
      idx.push(a, a + w, a + 1, a + 1, a + w, a + w + 1);
    }
  }
  return {
    attribs: { aPos: { size: 3, data: pos }, aCol: { size: 3, data: col } },
    indices: idx,
    center: [x0 + SIZE / 2, 8, z0 + SIZE / 2], radius: SIZE * 0.75
  };
}

function stop() {
  for (var i = 0; i < timers.length; i++) clearInterval(timers[i]);
  timers = [];
}

function frame() {
  var c = kb.config(), speed = c.speed === undefined ? 1.5 : c.speed, range = c.range || 160;
  cam.yaw += 0.012 * speed / 1.5;
  cam.x += -Math.sin(cam.yaw) * speed;
  cam.z += Math.cos(cam.yaw) * speed;
  // keep the flight over the terrain
  cam.x = Math.max(40, Math.min(TILES * SIZE - 40, cam.x));
  cam.z = Math.max(40, Math.min(TILES * SIZE - 40, cam.z));
  kb.glUniforms(LAYER, { uCam: [cam.x, cam.z, cam.yaw] });
  kb.glTileView(SET, [cam.x, 8, cam.z], range);
}

function apply() {
  stop();
  if (!kb.supports("glTiles")) { kb.toast("Streamed tiles need keyboard 11.2.46 or newer"); return; }
  kb.glTileClear(SET);
  built = 0;
  queue = [];
  for (var tz = 0; tz < TILES; tz++) for (var tx = 0; tx < TILES; tx++) queue.push([tx, tz]);
  // the tiles around the start come first, so the first picture is not a hole
  var mid = TILES / 2;
  queue.sort(function (a, b) { return Math.hypot(a[0] - mid, a[1] - mid) - Math.hypot(b[0] - mid, b[1] - mid); });
  kb.overlay([{ type: "gl", id: LAYER, vert: V, frag: F, tiles: SET, depth: true, fps: 30, scale: 0.7,
    clear: "#9fd0ff", uniforms: { uCam: [cam.x, cam.z, cam.yaw] } }]);
  timers.push(setInterval(function () {
    if (queue.length === 0) return;
    var t = queue.shift();
    kb.glTile(SET, "t" + t[0] + "_" + t[1], makeTile(t[0], t[1]));
    built++;
    if (queue.length === 0) kb.log("tiles built: " + built + " " + JSON.stringify(kb.glTiles(SET)));
  }, 40));
  timers.push(setInterval(frame, 50));
}

setTimeout(apply, 600);
kb.on("show", apply);
kb.on("hide", stop);
kb.on("option", apply);
