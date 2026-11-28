// A skinned model: tentacle.glb has three bones (Bone0, Bone1, Bone2) and one clip, "wave".
// anim plays the clip, pose turns the tip bone on top of it, kb.scene changes both later without rebuilding anything.

var LAYER = "skin";
var timer = null;
var angle = 0;

function describe() {
  return {
    models: { tentacle: { src: "tentacle.glb", fit: 1.5, center: "base" } },
    camera: { pos: [0, 1.1, 3.2], target: [0, 0.8, 0], fov: 50 },
    ambient: "#2a2e40",
    lights: [{ type: "sun", dir: [-0.4, -1, -0.5], intensity: 0.9 }],
    objects: [
      { id: "floor", model: "plane", scale: [8, 1, 8], material: { color: "#20242e" } },
      { id: "t", model: "tentacle", anim: "wave" }
    ]
  };
}

function stop() {
  if (timer) { clearInterval(timer); timer = null; }
}

function tune() {
  var c = kb.config();
  kb.scene(LAYER, { objects: { t: {
    anim: { clip: "wave", speed: c.speed === undefined ? 1 : c.speed },
    pose: { Bone2: { rot: [0, 0, c.bend || 0] } }
  } } });
}

function apply() {
  var c = kb.config();
  stop();
  if (!kb.supports("scene3dSkin")) { kb.toast("This keyboard version has no skeletal animation (11.2.42 or newer)"); return; }
  kb.overlay([{ type: "gl", id: LAYER, fps: 30, scale: 0.75, scene: describe() }]);
  tune();
  if (c.orbit !== false) {
    timer = setInterval(function () {
      angle += 0.02;
      kb.scene(LAYER, { camera: { pos: [Math.sin(angle) * 3.2, 1.1, Math.cos(angle) * 3.2] } });
    }, 50);
  }
}

setTimeout(apply, 600);
kb.on("show", apply);
kb.on("hide", stop);
kb.on("option", apply);
