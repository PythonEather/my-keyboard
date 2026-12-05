--[=[ @plugin
{
  "id": "bench.scene_lua",
  "name": "Benchmark: 3D scene (Lua)",
  "version": "1.1",
  "description": "A repeatable test for the 3D scene, written in Lua. The scene is updated 30 times a second from the keyboard's frame event (setInterval cannot do that: it waits at least 50 ms). By default the objects stand still and only the camera orbits, so the line shows what drawing costs without the script moving objects. Turn on \"Move a quarter of the objects\" to add the script's own cost. Run it per object count (100, 500, 2000) before and after an update, and compare the saved lines in Diagnostics -> Share report.",
  "icon": "📐",
  "config": [
    { "id": "objects", "title": "Objects", "type": "slider", "min": 100, "max": 2000, "step": 100, "default": 500 },
    { "id": "seconds", "title": "Test length (seconds)", "type": "slider", "min": 10, "max": 60, "step": 5, "default": 20 },
    { "id": "moving", "title": "Move a quarter of the objects each frame", "type": "toggle", "default": false },
    { "id": "run", "title": "Run the test when the keyboard opens", "type": "toggle", "default": false }
  ]
}
]=]

-- How to use it (needs 12.1.0 beta 10 or newer):
--   1. Diagnostics -> turn on "Collect timings". Turn off safe mode.
--   2. Here: pick the number of objects and turn "Run the test" on. Leave "Move a quarter" off to measure drawing alone.
--   3. Close the keyboard and open it again. The scene plays for the chosen time, then a message says the line was saved.
--   4. Turn "Run the test" off, repeat for the other counts (and once with "Move a quarter" on), then Diagnostics -> Share report.
-- The camera always orbits, because a still scene is not redrawn and would cost nothing. The scene is updated 30 times a second from the
-- "frame" event (version 1.1; version 1.0 used setInterval, which cannot go faster than every 50 ms, so it updated only about 18 times a second).
-- The same objects and the same movements are used on every run, so lines can be compared with each other and with the JavaScript
-- version (Benchmark: 3D scene), which always moves a quarter of the objects.

local LAYER = "bench"
local endTimer = nil
local animating = false
local acc, angle, tick, dist, count, moving = 0, 0, 0, 0, 0, false
local finished = false   -- one run per switch-on: the next opening of the keyboard does not start it again
local running = false

local function cols(n) return math.ceil(math.sqrt(n)) end

local function objectList(n)
  local c = cols(n)
  local list = {
    { id = "floor", model = "plane", scale = { c * 1.2 + 4, 1, c * 1.2 + 4 }, material = { color = "#2a2f3a", specular = 0.1 } },
  }
  local half = (c - 1) * 0.6
  local colors = { "#00e5ff", "#ff3d7f", "#b6ff3d" }
  for i = 0, n - 1 do
    local x = (i % c) * 1.2 - half
    local z = (i // c) * 1.2 - half
    list[#list + 1] = {
      id = "o" .. i, model = "cube", pos = { x, 0.3, z }, scale = { 0.6, 0.6, 0.6 },
      material = { color = colors[(i % 3) + 1], specular = 0.4, shininess = 32 },
    }
  end
  return list
end

local function describe(n)
  local c = cols(n)
  local d = c * 1.2 + 3
  return {
    camera = { pos = { 0, d * 0.55, d }, target = { 0, 0, 0 }, fov = 55 },
    ambient = "#2a2e40",
    lights = {
      { type = "sun", dir = { -0.4, -1, -0.3 }, color = "#fff4e0", intensity = 0.8 },
      { type = "point", pos = { 0, 3, 0 }, color = "#ff6a3d", intensity = 2.5, range = 12 },
    },
    objects = objectList(n),
  }
end

local function stop()
  animating = false
  if endTimer then clearTimeout(endTimer); endTimer = nil end
  if running then running = false; kb.bench("cancel") end
end

-- allowMeasure: only a real opening of the keyboard starts a measured run (a change of an option while Settings is open does not)
local function start(allowMeasure)
  local c = kb.config()
  local n = math.max(1, math.min(2000, c.objects or 500))
  local secs = math.max(5, math.min(120, c.seconds or 20))
  moving = c.moving == true
  stop()
  if not kb.supports("scene3d") then kb.toast("This keyboard version has no 3D scenes"); return end
  local measure = allowMeasure == true and c.run == true and not finished and kb.supports("bench")
  kb.overlay({ { type = "gl", id = LAYER, fps = 30, scale = 0.75, scene = describe(n) } })
  if not measure then return end

  local err = kb.bench("begin", "scene lua", n)
  if err ~= nil and err ~= "" then kb.toast(tostring(err)); return end
  running = true
  count = n
  acc, angle, tick = 0, 0, 0
  dist = cols(n) * 1.2 + 3
  animating = true
  endTimer = setTimeout(function()
    animating = false
    running = false
    finished = true
    local line = kb.bench("end", (moving and "moving a quarter of the objects each frame" or "static objects, orbiting camera") .. ", 30 updates a second from the frame event")
    kb.toast((line ~= nil and line ~= "") and "Benchmark saved. Turn the test off, or pick another object count." or "Benchmark did not finish")
  end, secs * 1000)
end

-- one update every 33 ms, whatever the rate of the frame event (up to 60 a second): the same work on every run
kb.on("frame", function(dt)
  if not animating then return end
  acc = acc + dt
  if acc < 33 then return end
  acc = acc % 33
  angle = angle + 0.02
  tick = tick + 1
  local patch = { camera = { pos = { math.sin(angle) * dist, dist * 0.55, math.cos(angle) * dist } } }
  if moving then
    local objs = {}
    -- every fourth object turns: count / 4 changes cross from the script to the keyboard in each update
    for i = tick % 4, count - 1, 4 do objs["o" .. i] = { rot = { 0, (angle * 60 + i * 7) % 360, 0 } } end
    patch.objects = objs
  end
  kb.scene(LAYER, patch)
end)

setTimeout(function() start(false) end, 600)
kb.on("show", function() start(true) end)
kb.on("hide", stop)
kb.on("option", function() finished = false; start(false) end)
