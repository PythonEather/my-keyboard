--[=[ @plugin
{
  "id": "bench.luahelpers",
  "name": "Benchmark: Lua JSON and math",
  "version": "1.0",
  "description": "A repeatable test for the native helpers of Lua mods (12.1.0 alpha 21): it parses the same JSON text many times with kb.json.decode and shows the average time, and builds a few thousand transforms with kb.mat4. Run it with Diagnostics → Performance → \"Native JSON for Lua plugins\" on, close the keyboard, run it with the switch off, and compare.",
  "icon": "🧮",
  "config": [
    { "id": "objects", "title": "Objects in the JSON text", "type": "slider", "min": 100, "max": 1000, "step": 100, "default": 500 },
    { "id": "rounds", "title": "Parses", "type": "slider", "min": 10, "max": 100, "step": 10, "default": 30 },
    { "id": "run", "title": "Run the JSON test", "type": "button" },
    { "id": "runmath", "title": "Run the matrix test", "type": "button" }
  ]
}
]=]

-- How to use it (needs 12.1.0 alpha 21 or newer):
--   1. Here: pick the size of the text and press "Run the JSON test". The text is parsed once per timer tick, so the time limit
--      of a script call is never reached; the toast shows the average time of one parse and which parser was used.
--   2. Diagnostics -> Performance (alpha): turn "Native JSON for Lua plugins" off, close the keyboard, open it, run the test again.
--   3. "Run the matrix test" builds 2000 world matrices a round (fromTRS, multiply, invert) with and without reusing tables.
-- A phone shows other numbers than a computer: the Lua parser is slower there, the C one much less so.

local function now() return kb.util.now() end

local function makeText(objects)
  local parts = {}
  for i = 1, objects do
    parts[#parts + 1] = string.format(
      '{"id":%d,"name":"item %d","pos":[%d.5,%d,%d],"tags":["a","b\\n","c\\u00e9"],"on":true,"x":null,"w":1.25e2}',
      i, i, i, i * 2, i * 3)
  end
  return "[" .. table.concat(parts, ",") .. "]"
end

local running = false

local function runJson()
  if running then return end
  local c = kb.config()
  local objects = math.max(100, math.min(1000, c.objects or 500))
  local rounds = math.max(10, math.min(100, c.rounds or 30))
  local text = makeText(objects)
  local native = kb.supports("luaNativeJson")
  local total, done, count = 0, 0, 0
  running = true

  local function step()
    local t0 = now()
    local ok, value = pcall(kb.json.decode, text)
    total = total + (now() - t0)
    if not ok then
      running = false
      kb.toast("JSON test failed: " .. tostring(value))
      return
    end
    count = #value
    done = done + 1
    if done < rounds then
      setTimeout(step, 5)
      return
    end
    running = false
    kb.toast(string.format("%s: %d objects (%d characters), %.1f ms for one parse (%d parses)",
      native and "C parser" or "Lua parser", count, #text, total / rounds, rounds))
  end
  setTimeout(step, 50)
end

local function runMath()
  if running then return end
  running = true
  local n, rounds = 2000, 20
  local pos, scl = { 1, 2, 3 }, { 1, 1, 1 }
  local q = kb.quat.fromAxisAngle({ 0, 1, 0 }, 0.5)
  local parent = kb.mat4.fromTRS({ 0, 1, 0 }, q, { 2, 2, 2 })
  local totalNew, totalReuse = 0, 0
  local round = 0

  local function step()
    round = round + 1
    -- a new table for every result
    local t0 = now()
    for i = 1, n do
      pos[1] = i
      local local_m = kb.mat4.fromTRS(pos, q, scl)
      local world = kb.mat4.multiply(parent, local_m)
      kb.mat4.invert(world)
    end
    totalNew = totalNew + (now() - t0)
    -- the same three tables every time
    local a, b, c = {}, {}, {}
    t0 = now()
    for i = 1, n do
      pos[1] = i
      kb.mat4.fromTRS(pos, q, scl, a)
      kb.mat4.multiply(parent, a, b)
      kb.mat4.invert(b, c)
    end
    totalReuse = totalReuse + (now() - t0)
    if round < rounds then
      setTimeout(step, 5)
      return
    end
    running = false
    kb.toast(string.format("%d matrices a round: %.1f ms with new tables, %.1f ms reusing tables (average of %d rounds)",
      n, totalNew / rounds, totalReuse / rounds, rounds))
  end
  setTimeout(step, 50)
end

kb.on("option", function(e)
  if e.id == "run" then runJson()
  elseif e.id == "runmath" then runMath() end
end)
