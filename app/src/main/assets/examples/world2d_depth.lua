--[=[ @plugin
{
  "id": "example.world2d_depth",
  "name": "2.5D battle",
  "version": "1.0",
  "description": "kb.world2d depth: 3D buildings, shadows, flying units, day and night, lights, glow, lines, text and bars",
  "icon": "🌗",
  "permissions": ["screen"],
  "display": "landscape"
}
]=]

-- Needs 12.3.0 beta 13 or newer, and a phone with OpenGL ES 3.
-- Tap: airstrike. Drag: move the camera. Two fingers: zoom.

local UNITS = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAEAAAAAgCAYAAACinX6EAAABCUlEQVR42u1YyxGFIAwEhhIswvRAEzRCMTZiE/YgRdAD78TMw8FPRByB7MmRA9nNhySMEQgEQsfg4UMp5d+8eFkW/gUBRO8R0L0Askajx3FMpqu1lmcL4JwravwwDNnk13VNngGAx4qQjIB5nouQ11pne32PfDgDAI+JBrmtynvhlWF4ZCDn/Hb1PyK/EaGtIngU9nsiXHWkaI08VoQqX4EnXoxQJ5oXwBiT/D9NEzVCXaRA8HS3Apz1A6IGAph3/a8rvNQMiVq8iBHhKvkoBcI+4OlZwFobtcLhnjv7AAA47Qax0SKf7tlL5zIAHA1DLHsYyp3WXkqHcuNwC5UdA1qJMQKBQCD0ix+Km3eNbWuZxgAAAABJRU5ErkJggg=="
local W, H, PER_SIDE, RANGE = 32, 18, 10, 5.5
local COLOR = { "#FF6B5E", "#5EA8FF" }
local LAMPS = { { 9, 4 }, { 23, 4 }, { 9, 14 }, { 23, 14 } }

local world, timer, last
local open = false
local tanks, shells, bombs, spawns, choppers = {}, {}, {}, {}, {}
local score = { 0, 0 }
local clock, shake, sx, sy = 0, 0, 0, 0

local function rnd(a, b) return a + math.random() * (b - a) end

local function hud()
  if not world then return end
  kb.overlay({ world:element(),
    { type = "text", x = 16, y = 24, text = "RED " .. score[1] .. "  :  " .. score[2] .. " BLUE    tap = airstrike", size = 15, bold = true, color = "#FFFFFF" } })
end

local function boom(x, y, big)
  for _ = 1, big and 5 or 2 do
    world:sprite({ x = x + rnd(-0.3, 0.3), y = y + rnd(-0.3, 0.3), size = big and rnd(1.6, 2.6) or 1.1, shape = "glow",
      color = math.random() < 0.5 and "#FF8A1E" or "#FFD23F", top = true, life = rnd(0.25, 0.55), rise = 0.6 })
  end
  world:light({ x = x, y = y, radius = big and 6 or 3, color = "#FFA040", strength = big and 1.3 or 0.8, life = big and 0.7 or 0.3 })
  if big then
    for _ = 1, 9 do
      local a, far = rnd(0, 6.28), rnd(0.6, 1.8)
      world:line(x, y, x + math.cos(a) * far, y + math.sin(a) * far, { color = "#FFF0A0", width = 0.05, glow = true, life = 0.3 })
    end
    for _ = 1, 4 do
      world:sprite({ x = x + rnd(-0.4, 0.4), y = y + rnd(-0.3, 0.3), size = rnd(0.7, 1.3), color = "#2E2E33", alpha = 0.6,
        soft = true, top = true, life = rnd(1.2, 2.2), rise = rnd(0.5, 1.1) })
    end
    world:setTile(math.floor(x), math.floor(y), "#3B3A2C")
    shake = math.min(shake + 7, 14)
  end
end

local function spawn(team, ace)
  local x = team == 1 and rnd(4, 7) or rnd(25, 28)
  local facing = team == 1 and 0 or 180
  local u = world:unit({ x = x, y = rnd(3, 15), size = 1.2, speed = rnd(1.4, 2.2), sprite = 1, tint = COLOR[team], turn = true,
    angle = facing, bar = 1 })
  tanks[#tanks + 1] = { u = u, team = team, hp = 100, wait = rnd(0.5, 1.5), think = 0, aim = facing,
    turret = world:sprite({ parent = u, sprite = 2, size = 1.2, tint = COLOR[team], angle = facing }) }
  if ace then world:text(0, -1.15, "ACE", { parent = u, size = 0.34, color = "#FFE45E" }) end
end

local function hurt(tank, damage)
  if tank.gone then return end
  tank.hp = tank.hp - damage
  world:text(tank.u.x, tank.u.y - 0.8, "-" .. damage, { size = 0.45, color = "#FF8A80", life = 0.9, rise = 1.2 })
  if tank.hp <= 0 then
    tank.gone = true
    local enemy = 3 - tank.team
    score[enemy] = score[enemy] + 1
    boom(tank.u.x, tank.u.y, true)
    world:remove(tank.u)   -- takes the turret, the bar and the name with it
    spawns[#spawns + 1] = { team = tank.team, wait = 2.5 }
    hud()
  else
    tank.u.bar = tank.hp / 100
  end
end

local function nearest(tank)
  local best, bestd
  local x, y = tank.u.x, tank.u.y
  for _, other in ipairs(tanks) do
    if other.team ~= tank.team and not other.gone then
      local d = (other.u.x - x) ^ 2 + (other.u.y - y) ^ 2
      if not bestd or d < bestd then best, bestd = other, d end
    end
  end
  return best, bestd and math.sqrt(bestd)
end

local function fight(dt)
  for _, t in ipairs(tanks) do
    if not t.gone then
      t.wait, t.think = t.wait - dt, t.think - dt
      local target, far = nearest(t)
      if target then
        local x, y, tx, ty = t.u.x, t.u.y, target.u.x, target.u.y
        local angle = math.deg(math.atan(ty - y, tx - x))
        local turnBy = (angle - t.aim + 540) % 360 - 180
        t.aim = t.aim + math.max(-180 * dt, math.min(180 * dt, turnBy))
        t.turret.angle = t.aim
        if t.think <= 0 then
          t.think = rnd(0.8, 1.6)
          if far > RANGE then
            world:order(tx + rnd(-2, 2), ty + rnd(-2, 2), { t.u })
          else
            t.u.goal = nil
            t.u.path = nil
          end
        end
        if far <= RANGE and t.wait <= 0 and math.abs(turnBy) < 12 then
          t.wait = rnd(1.0, 1.8)
          local mx, my = x + math.cos(math.rad(angle)) * 0.8, y + math.sin(math.rad(angle)) * 0.8
          world:sprite({ x = mx, y = my, size = 1.1, shape = "glow", color = "#FFE08A", top = true, life = 0.15 })
          world:light({ x = mx, y = my, radius = 2.5, color = "#FFE08A", strength = 0.8, life = 0.15 })
          local s = world:sprite({ x = mx, y = my, w = 0.6, h = 0.12, angle = angle, shape = "rect", glow = true, color = "#FFF27A", top = true })
          shells[#shells + 1] = { s = s, x = mx, y = my, target = target, age = 0, time = math.max(0.05, far / 14) }
        end
      end
    end
  end
  for i = #tanks, 1, -1 do
    if tanks[i].gone then table.remove(tanks, i) end
  end
end

local function airstrike(x, y)
  local mark = world:outline(x - 1.5, y - 1.5, 3, 3, { color = "#FF3B30", width = 0.09, glow = true })
  local bomb = world:sprite({ x = x, y = y, w = 0.35, h = 0.8, color = "#20242A", lift = 7, shadow = true, top = true })
  bombs[#bombs + 1] = { x = x, y = y, mark = mark, bomb = bomb, lift = 7, speed = 2 }
end

local function move(dt)
  for i = #shells, 1, -1 do
    local p = shells[i]
    p.age = p.age + dt
    local k = p.age / p.time
    if not p.target.gone then p.tx, p.ty = p.target.u.x, p.target.u.y end
    local tx, ty = p.tx or p.x, p.ty or p.y
    if k >= 1 then
      world:removeSprite(p.s)
      table.remove(shells, i)
      boom(tx, ty, false)
      hurt(p.target, math.random(18, 30))
    else
      p.s.x, p.s.y = p.x + (tx - p.x) * k, p.y + (ty - p.y) * k
    end
  end
  for i = #bombs, 1, -1 do
    local b = bombs[i]
    b.speed = b.speed + 14 * dt
    b.lift = b.lift - b.speed * dt
    if b.lift <= 0 then
      world:removeSprite(b.bomb)
      b.mark.remove()
      table.remove(bombs, i)
      for _ = 1, 3 do boom(b.x + rnd(-1.2, 1.2), b.y + rnd(-1.2, 1.2), true) end
      for _, t in ipairs(tanks) do
        if not t.gone and (t.u.x - b.x) ^ 2 + (t.u.y - b.y) ^ 2 < 9 then hurt(t, 100) end
      end
    else
      b.bomb.lift = b.lift
    end
  end
  for i = #spawns, 1, -1 do
    local p = spawns[i]
    p.wait = p.wait - dt
    if p.wait <= 0 then
      table.remove(spawns, i)
      spawn(p.team)
    end
  end
  -- two helicopters circle high up; their shadows stay on the ground
  for i, c in ipairs(choppers) do
    local a = clock * 0.45 + i * math.pi
    local x, y = 16 + math.cos(a) * 9, 9 + math.sin(a) * 5
    c.body.x, c.body.y = x, y
    c.rotor.x, c.rotor.y, c.rotor.angle = x, y, (clock * 900) % 360
    c.lamp.x, c.lamp.y = x, y
    c.light.x, c.light.y = x, y
  end
  -- screen shake, on top of wherever the camera is
  shake = math.max(0, shake - dt * 30)
  local nx, ny = rnd(-shake, shake), rnd(-shake, shake)
  if shake > 0 or sx ~= 0 or sy ~= 0 then
    if shake == 0 then nx, ny = 0, 0 end
    world:camera(world.camx - sx + nx, world.camy - sy + ny)
    sx, sy = nx, ny
  end
end

-- 40 second day: it starts in daylight and is dark around second 20
local function sky()
  local night = math.max(0, math.min(1, 0.5 - math.cos(clock * math.pi / 20) * 0.9))
  local function mix(a, b) return math.floor(a + (b - a) * night) end
  world:ambient(string.format("#%02X%02X%02X", mix(255, 58), mix(255, 66), mix(255, 112)))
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
  local dt = math.min((now - last) / 1000, 0.1)
  last = now
  clock = clock + dt
  fight(dt)
  move(dt)
  sky()
  world:update(dt)
  timer = setTimeout(loop, math.max(4, 16 - (kb.clock() - now)))
end

local function start()
  if not open then return end
  stop()
  tanks, shells, bombs, spawns, choppers = {}, {}, {}, {}, {}
  score, clock, shake, sx, sy = { 0, 0 }, 0, 0, 0, 0
  -- team = "none": no tank can be selected, so every tap is an airstrike
  world = kb.world2d.new({ width = W, height = H, tile = 40, zoom = 0.85, atlas = UNITS, cols = 2, rows = 1,
    relief = true, team = "none" })
  world:fill(function(x, y)
    if y == 8 or y == 9 or x == 15 or x == 16 then return "#6E6A62", false end
    return (x + y) % 2 == 0 and "#5A7F3C" or "#557A38", false
  end)
  for _, b in ipairs({ { 12, 3, 2, 2, 2.0, "#B86B4B" }, { 19, 3, 2, 2, 1.4, "#8D99A6" }, { 12, 12, 3, 2, 1.0, "#C2A25A" },
      { 18, 12, 2, 2, 2.4, "#7C8BA1" }, { 6, 11, 2, 1, 1.0, "#9A7B66" }, { 24, 6, 2, 1, 1.0, "#9A7B66" } }) do
    world:building({ x = b[1], y = b[2], w = b[3], h = b[4], tall = b[5] * 40, color = b[6] })
  end
  for _, l in ipairs(LAMPS) do
    world:line(l[1], l[2], l[1], l[2] - 1.2, { color = "#3A3F46", width = 0.1, top = true })
    world:sprite({ x = l[1], y = l[2] - 1.2, size = 0.9, shape = "glow", color = "#FFD48A", top = true })
    world:light({ x = l[1], y = l[2], radius = 5, color = "#FFC870", strength = 0.7 })
  end
  for i = 1, 2 do
    choppers[i] = {
      body = world:sprite({ size = 0.7, color = COLOR[i], lift = 2.4, shadow = true, top = true }),
      rotor = world:sprite({ w = 1.5, h = 0.1, shape = "rect", color = "#D8DEE6", lift = 2.6, shadow = true, top = true }),
      lamp = world:sprite({ size = 1.0, shape = "glow", color = COLOR[i], lift = 2.4, top = true }),
      light = world:light({ radius = 3.5, color = COLOR[i], strength = 0.6 }),
    }
  end
  for i = 1, PER_SIDE do spawn(1, i == 1); spawn(2, i == 1) end
  world:centerOn(16, 9)
  kb.captureTouches(true)
  hud()
  last = kb.clock()
  loop()
end

kb.on("touch", function(e)
  if not world then return end
  local what, x, y = world:touch(e)
  if what == "tap" then airstrike(x, y) end
end)

kb.addButton({ title = "2.5D battle", icon = "🌗", toolbar = true, onClick = function()
  if not kb.supports("world2dDepth") then kb.toast("Needs 12.3.0 beta 13") return end
  kb.screenOpen({ keys = false })
end })
kb.on("screen", function(e)
  open = e.open
  if e.open then setTimeout(start, 400) else stop() end
end)
kb.on("hide", function() open = false; stop() end)
