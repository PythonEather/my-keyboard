--[=[ @plugin
{
  "id": "bench.moving_parts",
  "name": "Benchmark: moving parts",
  "version": "1.1",
  "description": "A stress test for the 3D scene: every object moves 30 times a second, like the parts of many vehicles. The test runs twice by itself, first with kb.scene and then with bulk move (kb.sceneMove), and saves one line for each.",
  "icon": "🏃",
  "config": [
    { "id": "parts", "title": "Moving parts", "type": "slider", "min": 100, "max": 2000, "step": 100, "default": 500 },
    { "id": "seconds", "title": "Test length (seconds)", "type": "slider", "min": 10, "max": 60, "step": 5, "default": 20 },
    { "id": "turn", "title": "Parts also turn", "type": "toggle", "default": false },
    { "id": "run", "title": "Run the test when the keyboard opens", "type": "toggle", "default": false }
  ]
}
]=]

local LAYER = "movers"
local count, cols, turn = 500, 23, false
local endTimer = nil
local animating, running, finished = false, false, false
local acc, t = 0, 0
local bulk, ticks = false, 0
local ids, pos, rot = {}, {}, {}

local function place(i)
  local half = (cols - 1) * 0.6
  return (i % cols) * 1.2 - half, (i // cols) * 1.2 - half
end

local function describe()
  local list = {
    { id = "floor", model = "plane", scale = { cols * 1.2 + 4, 1, cols * 1.2 + 4 }, material = { color = "#2a2f3a" } },
  }
  local colors = { "#00e5ff", "#ff3d7f", "#b6ff3d" }
  for i = 0, count - 1 do
    local x, z = place(i)
    list[#list + 1] = { id = "p" .. i, model = "cube", pos = { x, 0.3, z }, scale = { 0.5, 0.5, 0.5 },
      material = { color = colors[(i % 3) + 1] } }
  end
  local d = cols * 1.2 + 3
  return {
    camera = { pos = { 0, d * 0.55, d }, target = { 0, 0, 0 }, fov = 55 },
    ambient = "#2a2e40",
    lights = { { type = "sun", dir = { -0.4, -1, -0.3 }, intensity = 0.9 } },
    objects = list,
  }
end

local function stop()
  animating = false
  if endTimer then clearTimeout(endTimer); endTimer = nil end
  if running then running = false; kb.bench("cancel") end
end

-- one timed run; after the run with kb.scene, the run with bulk move starts by itself
local function measure(secs)
  local err = kb.bench("begin", bulk and "moving parts bulk" or "moving parts", count)
  if err ~= nil and err ~= "" then kb.toast(tostring(err)); return end
  running, animating, ticks = true, true, 0
  endTimer = setTimeout(function()
    running, animating = false, false
    local what = count .. (turn and " moving and turning, " or " moving, ")
      .. (bulk and "bulk move, " or "kb.scene, ") .. string.format("%.1f updates/s", ticks / secs)
    local line = kb.bench("end", what)
    if line == nil or line == "" then kb.toast("Benchmark did not finish"); return end
    if not bulk and kb.supports("sceneMove") then
      bulk = true
      measure(secs)
    else
      finished = true
      kb.toast("Both runs saved. Send a report from Diagnostics.")
    end
  end, secs * 1000)
end

local function start(allowMeasure)
  stop()
  local c = kb.config()
  count = math.max(100, math.min(2000, c.parts or 500))
  cols = math.ceil(math.sqrt(count))
  turn = c.turn == true
  local secs = math.max(10, math.min(60, c.seconds or 20))
  if not kb.supports("scene3d") then kb.toast("This keyboard version has no 3D scenes"); return end
  kb.overlay({ { type = "gl", id = LAYER, fps = 30, scale = 0.75, scene = describe() } })

  -- the ids and the two number lists are made once and written into on every tick
  ids, pos, rot = {}, {}, {}
  for i = 0, count - 1 do
    ids[i + 1] = "p" .. i
    local x, z = place(i)
    pos[i * 3 + 1], pos[i * 3 + 2], pos[i * 3 + 3] = x, 0.3, z
    rot[i * 3 + 1], rot[i * 3 + 2], rot[i * 3 + 3] = 0, 0, 0
  end
  local canBulk = kb.supports("sceneMove")
  if canBulk then kb.sceneGroup(LAYER, "parts", ids) end

  acc, t = 0, 0
  if allowMeasure == true and c.run == true and not finished and kb.supports("bench") then
    bulk = false
    measure(secs)
  else
    bulk = canBulk
    animating = true
  end
end

-- one update every 33 ms: each part goes round a small circle, so every one of them has a new place each time
kb.on("frame", function(dt)
  if not animating then return end
  acc = acc + dt
  if acc < 33 then return end
  acc = acc - 33
  if acc > 33 then acc = 0 end
  t = t + 1
  ticks = ticks + 1
  if bulk then
    for i = 0, count - 1 do
      local x, z = place(i)
      local a = t * 0.12 + i * 0.37
      pos[i * 3 + 1] = x + math.cos(a) * 0.3
      pos[i * 3 + 3] = z + math.sin(a) * 0.3
      if turn then rot[i * 3 + 2] = (t * 4 + i * 7) % 360 end
    end
    kb.sceneMove(LAYER, "parts", pos, turn and rot or nil)
    return
  end
  local objs = {}
  for i = 0, count - 1 do
    local x, z = place(i)
    local a = t * 0.12 + i * 0.37
    local part = { pos = { x + math.cos(a) * 0.3, 0.3, z + math.sin(a) * 0.3 } }
    if turn then part.rot = { 0, (t * 4 + i * 7) % 360, 0 } end
    objs["p" .. i] = part
  end
  kb.scene(LAYER, { objects = objs })
end)

setTimeout(function() start(false) end, 600)
kb.on("show", function() start(true) end)
kb.on("hide", stop)
kb.on("option", function() finished = false; start(false) end)
