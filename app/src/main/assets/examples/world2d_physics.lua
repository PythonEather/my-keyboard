--[=[ @plugin
{
  "id": "example.world2d_physics",
  "name": "2D platformer",
  "version": "1.0",
  "description": "kb.world2d physics: gravity, jumping, coins, spikes and a bouncing ball",
  "icon": "🏃",
  "permissions": ["screen"],
  "display": "landscape"
}
]=]

-- Needs 12.3.0 beta 15 or newer, and a phone with OpenGL ES 3.
-- Hold the arrows to run, tap Jump. Get the coins, miss the spikes, kick the ball.

local W, H = 40, 12
local SPEED, JUMP = 6, 10

local world, timer, last, player, ball
local open = false
local held, coins, total = {}, 0, 0

local function buttons()
  local y = world.vh - 90
  return {
    { id = "left", label = "◀", x = 20, y = y, w = 80, h = 68 },
    { id = "right", label = "▶", x = 112, y = y, w = 80, h = 68 },
    { id = "jump", label = "Jump", x = world.vw - 140, y = y, w = 120, h = 68 },
  }
end

local function hud()
  if not world then return end
  local out = { world:element() }
  for _, b in ipairs(buttons()) do
    out[#out + 1] = { type = "rect", x = b.x, y = b.y, w = b.w, h = b.h, radius = 14, color = "#90000000" }
    out[#out + 1] = { type = "text", x = b.x + b.w / 2, y = b.y + b.h / 2, text = b.label, size = 20, center = true, bold = true, color = "#FFFFFF" }
  end
  out[#out + 1] = { type = "text", x = world.vw / 2, y = 30, text = "Coins " .. coins .. "/" .. total, size = 18, center = true, bold = true, color = "#FFD84A" }
  kb.overlay(out)
end

local function respawn()
  player.x, player.y, player.vx, player.vy = 2.5, 8, 0, 0
end

local function solid(x, y)
  if y >= 10 then return x < 15 or x > 17 end   -- the floor, with a pit
  if y == 8 then return (x >= 7 and x <= 9) or (x >= 21 and x <= 23) end
  if y == 6 then return (x >= 11 and x <= 13) or (x >= 26 and x <= 29) end
  if x == 33 then return y >= 8 end
  return false
end

local function coin(x, y)
  total = total + 1
  local look = world:sprite({ x = x + 0.5, y = y + 0.5, size = 0.6, color = "#FFD84A" })
  world:trigger({ x = x + 0.2, y = y + 0.2, w = 0.6, h = 0.6, onEnter = function(body, t)
    if body ~= player then return end
    world:removeSprite(look)
    world:removeTrigger(t)
    coins = coins + 1
    hud()
  end })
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

local function loop()
  if not world then return end
  local now = kb.clock()
  local dt = math.min((now - last) / 1000, 0.05)
  last = now
  local run = 0
  for _, id in pairs(held) do
    if id == "left" then run = run - SPEED elseif id == "right" then run = run + SPEED end
  end
  player.vx = math.max(-SPEED, math.min(SPEED, run))
  ball.vx = ball.vx * (1 - dt * 0.4)   -- it slows down slowly
  world:update(dt)
  world:centerOn(player.x, player.y - 1)
  timer = setTimeout(loop, math.max(4, 16 - (kb.clock() - now)))
end

local function start()
  if not open then return end
  stop()
  held, coins, total = {}, 0, 0
  world = kb.world2d.new({ width = W, height = H, tile = 40, clear = "#1B2340" })
  world:fill(function(x, y)
    if solid(x, y) then return y <= 10 and "#5B8C3A" or "#7A5A3A", true end
    return "#1B2340", false
  end)
  for x = 15, 17 do
    world:sprite({ x = x + 0.5, y = 11.7, w = 0.8, h = 0.6, shape = "rect", color = "#E5484D" })
  end
  world:trigger({ x = 15, y = 11.2, w = 3, h = 0.8, onEnter = function(body)
    if body == player then respawn() end
  end })
  for _, c in ipairs({ { 8, 7 }, { 12, 5 }, { 16, 7 }, { 22, 7 }, { 27, 5 }, { 36, 9 } }) do coin(c[1], c[2]) end
  ball = world:body({ x = 20, y = 3, w = 0.7, h = 0.7, shape = "dot", color = "#3E8BFF", bounce = 0.7 })
  player = world:body({ x = 2.5, y = 8, w = 0.7, h = 0.9, color = "#FFFFFF", onTouch = function(me, other)
    if other == ball then
      ball.vx = ball.x >= me.x and 9 or -9
      ball.vy = -7
    end
  end })
  kb.captureTouches(true)
  hud()
  last = kb.clock()
  loop()
end

local function under(e)
  for _, b in ipairs(buttons()) do
    if e.x >= b.x and e.x <= b.x + b.w and e.y >= b.y and e.y <= b.y + b.h then return b.id end
  end
end

kb.on("touch", function(e)
  if not world then return end
  if e.type == "up" or e.type == "cancel" then
    held[e.pointer] = nil
    return
  end
  local id = under(e)
  if e.type == "down" and id == "jump" and player.onGround then player.vy = -JUMP end
  held[e.pointer] = id
end)

kb.addButton({ title = "2D platformer", icon = "🏃", toolbar = true, onClick = function()
  if not kb.supports("world2dPhysics") then kb.toast("Needs 12.3.0 beta 15") return end
  kb.screenOpen({ keys = false })
end })
kb.on("screen", function(e)
  open = e.open
  if e.open then setTimeout(start, 400) else stop() end
end)
kb.on("hide", function() open = false; stop() end)
