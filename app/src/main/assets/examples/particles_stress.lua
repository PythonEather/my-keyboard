--[=[ @plugin
{
  "id": "bench.particles_stress",
  "name": "Particle stress test",
  "version": "1.0",
  "description": "A fire-and-smoke scene made of 3D particles, to find what a phone can take. Raise the sliders until the frame time in Diagnostics goes bad, then compare quality tiers. Needs kb.supports(\"particles3d\") (12.1.0 beta 77).",
  "icon": "🔥",
  "config": [
    { "id": "emitters", "title": "Emitters", "type": "slider", "min": 1, "max": 16, "step": 1, "default": 4 },
    { "id": "rate", "title": "Particles per second, each emitter", "type": "slider", "min": 5, "max": 200, "step": 5, "default": 40 },
    { "id": "size", "title": "Biggest size (metres)", "type": "slider", "min": 0.1, "max": 2, "step": 0.1, "default": 0.6 },
    { "id": "soft", "title": "Soft round pictures (off: plain squares, the cheapest)", "type": "toggle", "default": true },
    { "id": "burst", "title": "A burst of 30 from every emitter each second", "type": "toggle", "default": false },
    { "id": "scalepct", "title": "Picture size (percent of the layer)", "type": "slider", "min": 40, "max": 100, "step": 10, "default": 75 }
  ]
}
]=]

-- How to use it (needs 12.1.0 beta 77):
--   1. Diagnostics -> turn on "Collect timings".
--   2. Open the keyboard. The camera orbits, so the scene is redrawn all the time.
--   3. Raise "Emitters" and "Particles per second" a step at a time and read the frame time. The Script log shows when a cap cuts the
--      request ("particles: ... tier allows ...") and when the governor thins the rate. Try the same numbers on Low, Medium and High.
--   4. Try big sizes: one particle that fills the screen costs more than a hundred small ones.

local LAYER = "ptest"
local burstTimer = nil
local angle = 0
local acc = 0
local animating = false
local names = {}

local function emitters(c)
  local n = math.max(1, math.min(16, c.emitters or 4))
  local rate = math.max(1, c.rate or 40)
  local size = math.max(0.05, c.size or 0.6)
  local shape = c.soft == false and "square" or "soft"
  local out = {}
  names = {}
  for i = 1, n do
    local a = (i - 1) / n * math.pi * 2
    local name = "e" .. i
    names[#names + 1] = name
    out[name] = {
      pos = { math.cos(a) * 2.5, 0.2, math.sin(a) * 2.5 },
      rate = rate, life = { 1, 2.2 }, speed = { 0.8, 1.8 }, dir = { 0, 1, 0 }, spread = 25,
      gravity = -0.3, drag = 0.4, size = { size * 0.4, size },
      color = { 1, 0.8, 0.45, 0.75 }, colorEnd = { 0.5, 0.2, 0.1, 0 },
      spin = { -60, 60 }, shape = shape, max = 256,
    }
  end
  return out
end

local function stop()
  animating = false
  if burstTimer then clearInterval(burstTimer); burstTimer = nil end
end

local function start()
  stop()
  if not kb.supports("scene3d") or not kb.supports("particles3d") then
    kb.toast("This keyboard version has no 3D particles (12.1.0 beta 77 or newer)")
    return
  end
  local c = kb.config()
  local scale = math.max(40, math.min(100, c.scalepct or 75)) / 100
  kb.overlay({ {
    type = "gl", id = LAYER, fps = 30, scale = scale,
    scene = {
      camera = { pos = { 0, 4, 8 }, target = { 0, 1, 0 }, fov = 55 },
      ambient = "#2a2e40",
      lights = { { type = "sun", dir = { -0.4, -1, -0.5 }, intensity = 0.9 } },
      objects = { { id = "floor", model = "plane", scale = { 14, 1, 14 }, material = { color = "#20242e" } } },
      particles = emitters(c),
    },
  } })
  animating = true
  if c.burst == true then
    burstTimer = setInterval(function()
      local patch = {}
      for _, name in ipairs(names) do patch[name] = { burst = 30 } end
      kb.scene(LAYER, { particles = patch })
    end, 1000)
  end
end

-- the camera moves 30 times a second at most, whatever the rate of the frame event
kb.on("frame", function(dt)
  if not animating then return end
  acc = acc + dt
  if acc < 33 then return end
  acc = acc - 33
  if acc > 33 then acc = 0 end
  angle = angle + 0.015
  kb.scene(LAYER, { camera = { pos = { math.sin(angle) * 8, 4, math.cos(angle) * 8 } } })
end)

setTimeout(start, 600)
kb.on("show", start)
kb.on("hide", stop)
kb.on("option", start)
