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

-- How to use it (needs 12.1.0 alpha 21 or newer; 12.1.0 alpha 22 or newer also saves each result as a line in Diagnostics → Share report,
-- if "Collect timings" is on):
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

-- A measured run (alpha 22): "begin" starts the report line, "end" saves it with the note. Without "Collect timings" there is no line, only the message.
local function beginLine(name, count)
  if not (kb.supports("bench") and kb.bench) then return false end
  local err = kb.bench("begin", name, count)
  return err == nil or err == ""
end

local function endLine(note)
  local line = kb.bench("end", note)
  return line ~= nil and line ~= ""
end

local function runJson()
  if running then return end
  local c = kb.config()
  local objects = math.max(100, math.min(1000, c.objects or 500))
  local rounds = math.max(10, math.min(100, c.rounds or 30))
  local text = makeText(objects)
  local native = kb.supports("luaNativeJson")
  local total, done, count = 0, 0, 0
  running = true
  local measuring = beginLine("lua json parse: " .. objects .. " objects", objects)

  local function step()
    local t0 = now()
    local ok, value = pcall(kb.json.decode, text)
    total = total + (now() - t0)
    if not ok then
      running = false
      if measuring then kb.bench("cancel") end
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
    local message = string.format("%s: %d objects (%d characters), %.1f ms for one parse (%d parses)",
      native and "C parser" or "Lua parser", count, #text, total / rounds, rounds)
    -- the note of a report line is cut at 60 characters, so it is a short one
    if measuring and endLine(string.format("%s, %.1f ms a parse, %d parses", native and "C parser" or "Lua parser", total / rounds, rounds)) then
      message = message .. " (saved in the report)"
    end
    kb.toast(message)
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
  local measuring = beginLine("lua matrices: " .. n .. " a round", n)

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
    local message = string.format("%d matrices a round: %.1f ms with new tables, %.1f ms reusing tables (average of %d rounds)",
      n, totalNew / rounds, totalReuse / rounds, rounds)
    if measuring and endLine(string.format("new %.1f ms, reused %.1f ms, %d rounds", totalNew / rounds, totalReuse / rounds, rounds)) then
      message = message .. " (saved in the report)"
    end
    kb.toast(message)
  end
  setTimeout(step, 50)
end

kb.on("option", function(e)
  if e.id == "run" then runJson()
  elseif e.id == "runmath" then runMath() end
end)
