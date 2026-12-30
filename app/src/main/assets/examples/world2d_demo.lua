--[=[ @plugin
{
  "id": "example.world2d_demo",
  "name": "2D world demo",
  "version": "1.1",
  "description": "kb.world2d: 200 units, drag to select, pathfinding, buildings, top-down and isometric",
  "icon": "🗺",
  "permissions": ["screen"],
  "display": "landscape"
}
]=]

-- Needs 12.3.0 beta 5 or newer, and a phone with OpenGL ES 3.
-- One finger drags the map. Hold, then drag, to select units. Two fingers zoom. Tap the ground to move the selection.

local world, timer, last
local open, building = false, false
local swallow = {}
local BUTTONS = { "Iso", "All", "None", "Build" }

local function hud()
  if not world then return end
  local out = { world:element() }
  for i, label in ipairs(BUTTONS) do
    local x = 10 + (i - 1) * 76
    out[#out + 1] = { type = "rect", x = x, y = 10, w = 70, h = 36, radius = 10,
      color = (label == "Build" and building) and "#FF2E7D32" or "#B0000000" }
    out[#out + 1] = { type = "text", x = x + 35, y = 28, text = label, size = 13, center = true, bold = true, color = "#FFFFFF" }
  end
  out[#out + 1] = { type = "text", x = 370, y = 28, text = #world:selected() .. " selected", size = 13, center = true, color = "#FFFFFF" }
  kb.overlay(out)
end

local function press(label)
  if label == "Iso" then world:setMode(world.mode == "iso" and "top" or "iso")
  elseif label == "All" then world:selectAll()
  elseif label == "None" then world:clearSelection()
  else building = not building; world:clearSelection() end
  hud()
end

local function stop()
  if timer then clearTimeout(timer); timer = nil end
  if world then
    world:destroy()
    world = nil
    kb.captureTouches(false)
    kb.clearOverlay()
  end
end

-- not setInterval: the app keeps 50 ms or more between its calls
local spent, updates = 0, 0
local function loop()
  if not world then return end
  local now = kb.clock()
  world:update(math.min((now - last) / 1000, 0.1))
  last = now
  local cost = kb.clock() - now
  spent, updates = spent + cost, updates + 1
  if updates == 300 then
    kb.log(string.format("world2d: %.1f ms per update", spent / updates))
    spent, updates = 0, 0
  end
  timer = setTimeout(loop, math.max(4, 16 - cost))
end

local function start()
  if not open then return end
  stop()
  world = kb.world2d.new({ width = 96, height = 96, tile = 32 })
  world:fill(function(x, y)
    if math.sin(x * 0.17) + math.cos(y * 0.13) > 1.45 then return "#2F6FA8", true end
    return (x + y) % 2 == 0 and "#4C8C3F" or "#478539", false
  end)
  for i = 0, 5 do
    world:building({ x = 30 + i * 6, y = 36, w = 3, h = 3, tall = 40, color = i % 2 == 0 and "#C08A4E" or "#8D99A6" })
  end
  local made, x, y = 0, 36, 46
  while made < 200 and y < 96 do
    if not world:blocked(x, y) then
      world:unit({ x = x + 0.5, y = y + 0.5, color = made < 100 and "#E53935" or "#1E88E5", speed = 3 })
      made = made + 1
    end
    x = x + 1
    if x >= 60 then x, y = 36, y + 1 end
  end
  world:centerOn(48, 48)
  building, swallow = false, {}
  kb.captureTouches(true)
  hud()
  last = kb.clock()
  loop()
end

kb.on("touch", function(e)
  if not world then return end
  if e.type == "down" and e.y >= 10 and e.y <= 46 then
    local i = math.floor((e.x - 10) / 76) + 1
    if BUTTONS[i] and e.x >= 10 then
      swallow[e.pointer] = true
      press(BUTTONS[i])
      return
    end
  end
  if swallow[e.pointer] then
    if e.type == "up" then swallow[e.pointer] = nil end
    return
  end
  local what, a, b = world:touch(e)
  if what == "tap" and building then
    world:building({ x = a - 1, y = b - 1, w = 2, h = 2, color = "#B0855A" })
  elseif what == "select" then
    hud()
  end
end)

kb.addButton({ title = "2D demo", icon = "🗺", toolbar = true, onClick = function() kb.screenOpen({ keys = false }) end })
kb.on("screen", function(e)
  open = e.open
  if e.open then setTimeout(start, 400) else stop() end
end)
kb.on("hide", function() open = false; stop() end)
