--[=[ @plugin
{
  "id": "example.world2d_sprites",
  "name": "2D sprites demo",
  "version": "1.0",
  "description": "kb.world2d: turning tanks and turrets, team colors, soft smoke and two picture sheets",
  "icon": "🎯",
  "permissions": ["screen"],
  "display": "landscape"
}
]=]

-- Needs 12.3.0 beta 12 or newer, and a phone with OpenGL ES 3.
-- Tap a tank, then tap the ground to send it there.

local UNITS = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAEAAAAAgCAYAAACinX6EAAABCUlEQVR42u1YyxGFIAwEhhIswvRAEzRCMTZiE/YgRdAD78TMw8FPRByB7MmRA9nNhySMEQgEQsfg4UMp5d+8eFkW/gUBRO8R0L0Askajx3FMpqu1lmcL4JwravwwDNnk13VNngGAx4qQjIB5nouQ11pne32PfDgDAI+JBrmtynvhlWF4ZCDn/Hb1PyK/EaGtIngU9nsiXHWkaI08VoQqX4EnXoxQJ5oXwBiT/D9NEzVCXaRA8HS3Apz1A6IGAph3/a8rvNQMiVq8iBHhKvkoBcI+4OlZwFobtcLhnjv7AAA47Qax0SKf7tlL5zIAHA1DLHsYyp3WXkqHcuNwC5UdA1qJMQKBQCD0ix+Km3eNbWuZxgAAAABJRU5ErkJggg=="
local FX = "data:image/png;base64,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"

local world, timer, last
local open = false
local tanks, turrets, smoke = {}, {}, {}
local clock, nextSmoke, nextDrive, side = 0, 0, 0, -1

local function hud()
  if not world then return end
  kb.overlay({ world:element(),
    { type = "text", x = 16, y = 24, text = "Turrets spin, smoke fades, two team colors, two picture sheets", size = 13, bold = true, color = "#FFFFFF" } })
end

local function stop()
  if timer then clearTimeout(timer); timer = nil end
  if world then
    world:destroy()
    world = nil
    tanks, turrets, smoke = {}, {}, {}
    kb.captureTouches(false)
    kb.clearOverlay()
  end
end

local function effects(dt)
  clock = clock + dt
  for i, t in ipairs(turrets) do t.angle = (clock * (50 + i * 20)) % 360 end
  if clock >= nextDrive then
    nextDrive, side = clock + 5, -side
    for i, u in ipairs(tanks) do
      if not u.selected then world:order(12 + side * (i <= 2 and 4 or -4), 7 + ((i - 1) % 2) * 3, { u }) end
    end
  end
  if clock >= nextSmoke then
    nextSmoke = clock + 0.25
    local puff = world:sprite({ x = 12, y = 4.6, sprite = 1, sheet = 2, size = 0.6, soft = true, top = true })
    smoke[#smoke + 1] = { sprite = puff, age = 0 }
  end
  for i = #smoke, 1, -1 do
    local p = smoke[i]
    p.age = p.age + dt
    if p.age >= 2.5 then
      world:removeSprite(p.sprite)
      table.remove(smoke, i)
    else
      local s = p.sprite
      s.x, s.y = 12 + p.age * 0.5, 4.6 - p.age * 0.7
      s.size, s.alpha = 0.6 + p.age * 0.6, 1 - p.age / 2.5
    end
  end
end

local function loop()
  if not world then return end
  local now = kb.clock()
  local dt = math.min((now - last) / 1000, 0.1)
  last = now
  effects(dt)
  world:update(dt)
  timer = setTimeout(loop, math.max(4, 16 - (kb.clock() - now)))
end

local function start()
  if not open then return end
  stop()
  world = kb.world2d.new({ width = 24, height = 16, tile = 48, atlas = UNITS, cols = 2, rows = 1,
    sheets = { { src = FX, cols = 1, rows = 1 } } })
  world:fill(function(x, y) return (x + y) % 2 == 0 and "#4C8C3F" or "#478539", false end)
  world:building({ x = 11, y = 5, w = 2, h = 1, color = "#8D99A6" })
  for i = 1, 4 do
    local color = i <= 2 and "#FF6B5E" or "#5EA8FF"
    local tank = world:unit({ x = i <= 2 and 8.5 or 16.5, y = 7.5 + ((i - 1) % 2) * 3, size = 1.4, speed = 1.5,
      sprite = 1, tint = color, turn = true })
    tanks[i] = tank
    turrets[i] = world:sprite({ parent = tank, sprite = 2, size = 1.4, tint = color })
  end
  world:centerOn(12, 7.5)
  clock, nextSmoke, nextDrive, side = 0, 0, 0, -1
  kb.captureTouches(true)
  hud()
  last = kb.clock()
  loop()
end

kb.on("touch", function(e)
  if world then world:touch(e) end
end)

kb.addButton({ title = "2D sprites", icon = "🎯", toolbar = true, onClick = function()
  if not kb.supports("world2dSprites") then kb.toast("Needs 12.3.0 beta 12") return end
  kb.screenOpen({ keys = false })
end })
kb.on("screen", function(e)
  open = e.open
  if e.open then setTimeout(start, 400) else stop() end
end)
kb.on("hide", function() open = false; stop() end)
