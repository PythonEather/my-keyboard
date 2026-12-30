--[=[ @plugin
{
  "id": "example.world2d_stress",
  "name": "2D world stress test",
  "version": "1.0",
  "description": "kb.world2d: a dense 256 x 256 city with skyscrapers and 100 to 2000 units",
  "icon": "🏙",
  "permissions": ["screen"],
  "display": "landscape"
}
]=]

-- Needs 12.3.0 beta 6 or newer. Slider: unit count. March: everyone keeps walking. Drag to pan, pinch to zoom.

local SIZE, MIN, MAX = 256, 100, 2000
local world, job, timer, last
local open, march, sliding = false, true, nil
local spawns, want = {}, 200
local swallow = {}
local frames, spent, worst, since, seconds, nextOrder, target = 0, 0, 0, 0, 0, 0, 0
local line = "Building the city..."
local TARGETS = { { 98, 98 }, { 158, 108 }, { 148, 158 }, { 103, 148 } }

local function screen() return kb.keyboardSize() end

local function sliderX(count)
  return 110 + (screen().width - 130) * (count - MIN) / (MAX - MIN)
end

local function hud()
  local s = screen()
  local out = {}
  if world and not job then out[1] = world:element() end
  local function box(x, y, w, h, color) out[#out + 1] = { type = "rect", x = x, y = y, w = w, h = h, radius = 8, color = color } end
  local function text(x, y, t) out[#out + 1] = { type = "text", x = x, y = y, text = t, size = 13, center = true, bold = true, color = "#FFFFFF" } end
  for i, label in ipairs({ "Iso", "March" }) do
    box(10 + (i - 1) * 76, 10, 70, 36, label == "March" and march and "#FF2E7D32" or "#B0000000")
    text(45 + (i - 1) * 76, 28, label)
  end
  box(164, 10, s.width - 174, 36, "#B0000000")
  text(164 + (s.width - 174) / 2, 28, line)
  local y = s.height - 34
  box(10, y - 14, s.width - 20, 36, "#C0000000")
  text(55, y + 4, want .. " units")
  box(110, y + 2, s.width - 130, 4, "#FF777777")
  box(sliderX(want) - 9, y - 5, 18, 18, "#FFFFEB3B")
  kb.overlay(out)
end

local function setUnits(count)
  while #world.units > count do world:remove(world.units[#world.units]) end
  for i = #world.units + 1, count do
    local p = spawns[i]
    world:unit({ x = p[1], y = p[2], color = i % 2 == 0 and "#E53935" or "#1E88E5", speed = 4 })
  end
  nextOrder = 0
end

local function loop()
  if not world or job then return end
  local now = kb.clock()
  if march and now >= nextOrder then
    nextOrder = now + 20000
    target = target % #TARGETS + 1
    world:selectAll()
    world:order(TARGETS[target][1], TARGETS[target][2])
    world:clearSelection()
  end
  world:update(math.min((now - last) / 1000, 0.1))
  last = now
  local cost = kb.clock() - now
  frames, spent, worst = frames + 1, spent + cost, math.max(worst, cost)
  if now - since >= 1000 then
    local st = world:stats()
    line = string.format("%.0f updates/s  %.1f ms  worst %.0f  hidden %d/%d",
      frames * 1000 / (now - since), spent / frames, worst, st.hidden, st.buildings)
    seconds = seconds + 1
    if seconds % 5 == 0 then kb.log("stress: " .. st.units .. " units, " .. line) end
    frames, spent, worst, since = 0, 0, 0, now
    hud()
  end
  timer = setTimeout(loop, math.max(4, 16 - cost))
end

-- streets every 5 tiles; each block is one skyscraper or four small houses
local function build()
  math.randomseed(7)
  world:fill(function(x, y)
    kb.pause()
    if x % 5 == 0 or y % 5 == 0 then return "#555B60", false end
    return (x // 5 + y // 5) % 2 == 0 and "#4C8C3F" or "#6D6A55", false
  end)
  for by = 0, SIZE // 5 - 1 do
    for bx = 0, SIZE // 5 - 1 do
      local x, y = bx * 5 + 1, by * 5 + 1
      local plaza = math.abs(bx - 25) <= 1 and math.abs(by - 25) <= 1
      if not plaza then
        if math.random() < 0.4 then
          world:building({ x = x, y = y, w = 4, h = 4, tall = math.random(100, 220), color = math.random() < 0.5 and "#8D99A6" or "#607D8B" })
        else
          for i = 0, 3 do
            world:building({ x = x + (i % 2) * 2, y = y + (i // 2) * 2, w = 2, h = 2, tall = math.random(14, 36), color = i % 2 == 0 and "#C08A4E" or "#B0573F" })
          end
        end
      end
      kb.pause()
    end
  end
  for y = 68, 188 do
    for x = 68, 188 do
      if not world:blocked(x, y) then spawns[#spawns + 1] = { x + 0.5, y + 0.5, (x - 128) ^ 2 + (y - 128) ^ 2 } end
    end
    kb.pause()
  end
  table.sort(spawns, function(a, b) return a[3] < b[3] end)
  setUnits(want)
end

local function stop()
  if job then job.cancel(); job = nil end
  if timer then clearTimeout(timer); timer = nil end
  if world then world:destroy(); world = nil end
  kb.captureTouches(false)
  kb.clearOverlay()
end

local function start()
  if not open then return end
  stop()
  world = kb.world2d.new({ width = SIZE, height = SIZE, tile = 32, mode = "iso" })
  world:centerOn(128, 128)
  spawns, sliding, swallow, line = {}, nil, {}, "Building the city..."
  kb.captureTouches(true)
  job = kb.slice(build, { budget = 12, every = 4,
    onDone = function()
      job = nil
      last, since, frames, spent, worst = kb.clock(), kb.clock(), 0, 0, 0
      hud()
      loop()
    end,
    onError = function(m) kb.log("stress: " .. tostring(m)) end })
  hud()
end

local function countAt(x)
  local n = MIN + (MAX - MIN) * (x - 110) / (screen().width - 130)
  return math.max(MIN, math.min(MAX, math.floor(n / 100 + 0.5) * 100))
end

kb.on("touch", function(e)
  if not world or job then return end
  if sliding == e.pointer then
    if e.type == "move" then
      want = countAt(e.x)
      hud()
    else
      sliding = nil
      setUnits(want)
    end
    return
  end
  if e.type == "down" and e.y >= screen().height - 48 then
    sliding, want = e.pointer, countAt(e.x)
    hud()
    return
  end
  if e.type == "down" and e.y >= 10 and e.y <= 46 and e.x >= 10 and e.x <= 156 then
    swallow[e.pointer] = true
    if e.x < 84 then world:setMode(world.mode == "iso" and "top" or "iso")
    else march, nextOrder = not march, 0 end
    hud()
    return
  end
  if swallow[e.pointer] then
    if e.type == "up" then swallow[e.pointer] = nil end
    return
  end
  world:touch(e)
end)

kb.addButton({ title = "2D stress", icon = "🏙", toolbar = true, onClick = function() kb.screenOpen({ keys = false }) end })
kb.on("screen", function(e)
  open = e.open
  if e.open then setTimeout(start, 400) else stop() end
end)
kb.on("hide", function() open = false; stop() end)
