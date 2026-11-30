--[=[ @plugin
{
  "id": "example.physics_demo",
  "name": "Physics demo",
  "version": "1.0",
  "description": "kb.physics (Jolt): a character walks and jumps on boxes, crates fall and pile up, a raycast shows what is ahead",
  "icon": "🧱",
  "permissions": []
}
]=]

-- Needs 12.0.0beta11 or newer. Everything is in one world; scene objects follow the bodies (bind).

local LAYER = "phys"
local world, hero, timer
local dir = 1
local t = 0

local function build()
  world = kb.physics.create({ gravity = { 0, -9.81, 0 } })
  -- scenery: a floor and two steps, ONE static body
  kb.physics.addBoxes(world, {
    { pos = { 0, -0.5, 0 },   size = { 8, 0.5, 8 } },
    { pos = { 2.5, 0.15, 0 }, size = { 0.8, 0.15, 1 } },
    { pos = { 3.3, 0.3, 0 },  size = { 0.8, 0.3, 1 } },
  })
  hero = kb.physics.addCharacter(world, { pos = { -3, 0, 0 }, radius = 0.3, height = 1.2,
    bind = { layer = LAYER, object = "hero", offset = { 0, 0.6, 0 } } })
  -- a few crates dropped from above: they fall, bounce, pile up, and go to sleep
  for i = 1, 6 do
    kb.physics.addBody(world, { shape = "box", size = { 0.25, 0.25, 0.25 }, mass = 2,
      pos = { 0.3 * (i % 3) - 0.3, 1 + 0.6 * i, -0.4 + 0.2 * (i % 2) },
      rot = { 0, 17 * i, 0 },
      bind = { layer = LAYER, object = "crate" .. i } })
  end
end

local function describe()
  local objects = {
    { id = "floor", model = "plane", scale = { 16, 1, 16 }, material = { color = "#2a2f3a" } },
    { id = "step1", model = "cube", pos = { 2.5, 0.15, 0 }, scale = { 1.6, 0.3, 2 },  material = { color = "#4a5268" } },
    { id = "step2", model = "cube", pos = { 3.3, 0.3, 0 },  scale = { 1.6, 0.6, 2 },  material = { color = "#5a6380" } },
    { id = "hero", model = "cylinder", scale = { 0.6, 1.2, 0.6 }, material = { color = "#00e5ff" } },
  }
  for i = 1, 6 do
    objects[#objects + 1] = { id = "crate" .. i, model = "cube", scale = { 0.5, 0.5, 0.5 },
      material = { color = (i % 2 == 0) and "#ff3d7f" or "#b6ff3d" } }
  end
  return {
    camera = { pos = { 0, 3, 7 }, target = { 0, 0.6, 0 }, fov = 55 },
    ambient = "#2a2e40",
    lights = { { type = "sun", dir = { -0.4, -1, -0.3 }, intensity = 0.9 } },
    objects = objects,
  }
end

local function stop()
  if timer then clearInterval(timer); timer = nil end
  if world then kb.physics.destroy(world); world = nil end
end

local function start()
  stop()
  if not kb.supports("physics") then
    kb.toast("This keyboard version has no physics (12.0.0beta11 or newer)")
    return
  end
  kb.overlay({ { type = "gl", id = LAYER, fps = 30, scale = 0.75, scene = describe() } })
  build()
  timer = setInterval(function()
    t = t + 1
    local st = kb.physics.state(world, hero)
    -- walk right and left over the steps; jump when something is in the way
    if st and st.pos[1] > 4.5 then dir = -1 elseif st and st.pos[1] < -3.5 then dir = 1 end
    local jump = 0
    local hit = kb.physics.raycast(world, { st.pos[1], st.pos[2] + 0.2, st.pos[3] }, { dir, 0, 0 }, 0.6)
    if hit and st.onGround then jump = 4 end
    kb.physics.move(world, hero, dir * 1.6, 0, jump)
    kb.physics.step(world, 1 / 30)
  end, 33)
end

setTimeout(start, 600)
kb.on("show", start)
kb.on("hide", stop)
