--[=[ @plugin
{
  "id": "example.world2d_terrain",
  "name": "2.5D terrain builder",
  "version": "1.0",
  "description": "kb.world2d terrain: paint roads and water, raise hills and cliffs, drive cars around",
  "icon": "⛰️",
  "permissions": ["screen"],
  "display": "landscape"
}
]=]

-- Needs 12.3.0 beta 14 or newer, and a phone with OpenGL ES 3.
-- Pick a tool at the top. Move: tap a car, tap the ground, drag the camera. Others: paint with one finger.

local W, H = 32, 20
local TOOLS = { "Move", "Road", "Water", "Raise", "Lower", "Grass", "Night", "Iso" }
local COLORS = { "#E5484D", "#3E8BFF", "#F2C744", "#FFFFFF" }

local world, timer, last, lamp
local open, night = false, false
local tool = "Move"
local cars, swallow, painted = {}, {}, {}

local function grass(x, y) return (x + y) % 2 == 0 and "#4C8C3F" or "#478539" end

local function hud()
  if not world then return end
  local out = { world:element() }
  for i, label in ipairs(TOOLS) do
    local x = 8 + (i - 1) * 64
    out[#out + 1] = { type = "rect", x = x, y = 10, w = 60, h = 34, radius = 9,
      color = (label == tool or (label == "Night" and night)) and "#FF2E7D32" or "#B0000000" }
    out[#out + 1] = { type = "text", x = x + 30, y = 27, text = label, size = 12, center = true, bold = true, color = "#FFFFFF" }
  end
  kb.overlay(out)
end

local function built(x, y)
  for _, b in ipairs(world.buildings) do
    if x >= b.x and x < b.x + b.w and y >= b.y and y < b.y + b.h then return true end
  end
  return false
end

local function paint(sx, sy)
  local tx, ty = world:toTile(sx, sy)
  local x, y = math.floor(tx), math.floor(ty)
  local key = y * W + x
  if x < 0 or y < 0 or x >= W or y >= H or painted[key] or built(x, y) then return end
  painted[key] = true   -- once per stroke, or a held finger would raise a tower
  if tool == "Road" then world:setTile(x, y, "road")
  elseif tool == "Water" then world:setTile(x, y, "water")
  elseif tool == "Grass" then world:setTile(x, y, grass(x, y))
  elseif tool == "Raise" then world:setLevel(x, y, world:level(x, y) + 1)
  elseif tool == "Lower" then world:setLevel(x, y, world:level(x, y) - 1) end
end

local function press(label)
  if label == "Night" then
    night = not night
    if night then world:ambient("#3A4270") else world:ambient() end
  elseif label == "Iso" then
    world:setMode(world.mode == "iso" and "top" or "iso")
  else
    tool = label
    world:clearSelection()
  end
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

-- each car keeps driving to some other piece of road
local function drive(dt)
  for _, c in ipairs(cars) do
    c.wait = c.wait - dt
    if c.wait <= 0 and not c.u.selected and not c.u.moving then
      c.wait = 1
      for _ = 1, 20 do
        local x, y = math.random(0, W - 1), math.random(0, H - 1)
        if world:isRoad(x, y) and not world:blocked(x, y) then
          world:order(x + 0.5, y + 0.5, { c.u })
          break
        end
      end
    end
  end
end

local function loop()
  if not world then return end
  local now = kb.clock()
  local dt = math.min((now - last) / 1000, 0.1)
  last = now
  drive(dt)
  world:update(dt)
  timer = setTimeout(loop, math.max(4, 16 - (kb.clock() - now)))
end

local function start()
  if not open then return end
  stop()
  cars, swallow, painted, tool, night = {}, {}, {}, "Move", false
  world = kb.world2d.new({ width = W, height = H, tile = 40, relief = true })
  world:fill(function(x, y) return grass(x, y), false end)
  -- a river
  for y = 0, H - 1 do
    local x = 19 + math.floor(math.sin(y * 0.5) * 1.4 + 0.5)
    world:setTile(x, y, "water")
    world:setTile(x + 1, y, "water")
  end
  -- roads; where one crosses the river it becomes a bridge
  world:road(2, 10, 30, 10)
  world:road(7, 3, 7, 17)
  world:road(7, 17, 16, 10)
  world:road(27, 3, 27, 10)
  world:road(7, 3, 27, 3)
  -- a hill that can be driven over, and a cliff with a ramp on its left side
  world:hill(13, 5, 4, 2)
  world:plateau(25, 13, 5, 4, 3)
  world:plateau(22, 14, 1, 2, 1)
  world:plateau(23, 14, 2, 2, 2)
  for _, b in ipairs({ { 4, 7, 2, 2, 1.4, "#B86B4B" }, { 9, 12, 2, 2, 1.0, "#C2A25A" }, { 23, 6, 2, 2, 2.0, "#7C8BA1" },
      { 27, 14, 2, 2, 1.2, "#D9D2C4" }, { 12, 14, 3, 2, 1.0, "#9A7B66" } }) do
    world:building({ x = b[1], y = b[2], w = b[3], h = b[4], tall = b[5] * 40, color = b[6] })
  end
  for i = 1, 8 do
    local u = world:unit({ x = 2.5 + i * 2, y = 10.5, size = 0.8, speed = 2.2, color = COLORS[(i - 1) % #COLORS + 1] })
    cars[i] = { u = u, wait = i * 0.4 }
  end
  world:light({ x = 7.5, y = 10.5, radius = 4, color = "#FFC870" })
  world:light({ x = 27.5, y = 10.5, radius = 4, color = "#FFC870" })
  world:light({ x = 27, y = 13.5, radius = 4, color = "#FFC870" })
  world:centerOn(16, 10)
  kb.captureTouches(true)
  hud()
  last = kb.clock()
  loop()
end

kb.on("touch", function(e)
  if not world then return end
  if e.type == "down" and e.y >= 10 and e.y <= 44 then
    local i = math.floor((e.x - 8) / 64) + 1
    if e.x >= 8 and TOOLS[i] then
      swallow[e.pointer] = true
      press(TOOLS[i])
      return
    end
  end
  if swallow[e.pointer] then
    if e.type == "up" or e.type == "cancel" then swallow[e.pointer] = nil end
    return
  end
  if tool == "Move" then
    world:touch(e)
  elseif e.type == "down" then
    painted = {}
    paint(e.x, e.y)
  elseif e.type == "move" then
    paint(e.x, e.y)
  end
end)

kb.addButton({ title = "2.5D terrain", icon = "⛰️", toolbar = true, onClick = function()
  if not kb.supports("world2dTerrain") then kb.toast("Needs 12.3.0 beta 14") return end
  kb.screenOpen({ keys = false })
end })
kb.on("screen", function(e)
  open = e.open
  if e.open then setTimeout(start, 400) else stop() end
end)
kb.on("hide", function() open = false; stop() end)
