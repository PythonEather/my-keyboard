--[=[ @plugin
{
  "id": "bench.luanoise",
  "name": "Benchmark: Lua noise",
  "version": "1.0",
  "description": "A repeatable test for the native noise functions (12.1.0 alpha 27): it makes the same grid of fractal noise three ways, with the Lua code that is in PLUGINS.md, with kb.noise.fbm (C code, one call a point) and with kb.noiseGrid (one call for the whole grid), compares the numbers and shows how long each took.",
  "icon": "🌄",
  "config": [
    { "id": "side", "title": "Grid side (points = side x side)", "type": "slider", "min": 20, "max": 140, "step": 10, "default": 70 },
    { "id": "rounds", "title": "Rounds", "type": "slider", "min": 5, "max": 50, "step": 5, "default": 10 },
    { "id": "run", "title": "Run the noise test", "type": "button" }
  ]
}
]=]

-- How to use it (needs 12.1.0 alpha 27 or newer; with "Collect timings" on, the result is also saved as a line in Diagnostics -> Share report):
--   1. Pick the size of the grid and press "Run the noise test". Each round makes the grid three ways, one round per timer tick,
--      so the time limit of a script call is never reached.
--   2. The toast shows the time of one round for each way, and whether the numbers were the same (they must be).
--   3. Diagnostics -> Performance (alpha): turn "Native noise functions" off, close the keyboard, open it, run again: the test then
--      says that kb.noise is not available.

local floor, abs = math.floor, math.abs

-- the Lua code of PLUGINS.md
local function ihash(x, z)
  local h = (x * 374761393 + z * 668265263) & 0xFFFFFFFF
  h = ((h ~ (h >> 13)) * 1274126177) & 0xFFFFFFFF
  h = h ~ (h >> 16)
  return h / 4294967296.0
end

local function vnoise(x, z)
  local xi, zi = floor(x), floor(z)
  local xf, zf = x - xi, z - zi
  local u, v = xf * xf * (3 - 2 * xf), zf * zf * (3 - 2 * zf)
  local a, b = ihash(xi, zi), ihash(xi + 1, zi)
  local c, d = ihash(xi, zi + 1), ihash(xi + 1, zi + 1)
  return a + (b - a) * u + (c - a) * v + (a - b - c + d) * u * v
end

local function fbm(x, z, oct)
  local s, a, f, n = 0, 0.5, 1, 0
  for i = 0, oct - 1 do
    s = s + a * vnoise(x * f + i * 17.3, z * f + i * 9.1)
    n = n + a; a = a * 0.5; f = f * 2.0
  end
  return s / n
end

local OCTAVES = 6
local X0, Z0, DX, DZ = -25.0, 10.0, 0.37, 0.41
local running = false

local function now() return kb.util.now() end

local function beginLine(name, count)
  if not (kb.supports("bench") and kb.bench) then return false end
  local err = kb.bench("begin", name, count)
  return err == nil or err == ""
end

local function run()
  if running then return end
  if not (kb.supports("luaNoise") and kb.noise) then
    kb.toast("kb.noise is not available (needs 12.1.0 alpha 27 and \"Native noise functions\" on)")
    return
  end
  local c = kb.config()
  local side = math.max(20, math.min(140, c.side or 70))
  local rounds = math.max(5, math.min(50, c.rounds or 10))
  local hasGrid = kb.supports("noiseGrid")
  local nfbm = kb.noise.fbm
  local tLua, tC, tGrid, done = 0, 0, 0, 0
  local same = true
  running = true
  local measuring = beginLine("noise: " .. side .. " x " .. side .. " points", side * side)

  local function step()
    local a, b = {}, {}
    local t0 = now()
    local k = 0
    for j = 0, side - 1 do
      local z = Z0 + j * DZ
      for i = 0, side - 1 do k = k + 1; a[k] = fbm(X0 + i * DX, z, OCTAVES) end
    end
    tLua = tLua + (now() - t0)
    t0 = now()
    k = 0
    for j = 0, side - 1 do
      local z = Z0 + j * DZ
      for i = 0, side - 1 do k = k + 1; b[k] = nfbm(X0 + i * DX, z, OCTAVES, 2.0, 0.5, 17.3, 9.1) end
    end
    tC = tC + (now() - t0)
    local g
    if hasGrid then
      t0 = now()
      g = kb.noiseGrid({ kind = "fbm", x = X0, z = Z0, dx = DX, dz = DZ, nx = side, nz = side, octaves = OCTAVES })
      tGrid = tGrid + (now() - t0)
    end
    if done == 0 then
      for q = 1, side * side do
        if a[q] ~= b[q] or (g and a[q] ~= g[q]) then same = false; break end
      end
    end
    done = done + 1
    if done < rounds then
      setTimeout(step, 5)
      return
    end
    running = false
    local lua, cc, gg = tLua / rounds, tC / rounds, tGrid / rounds
    local message = string.format("%d points a round (%d octaves): Lua code %.1f ms, kb.noise %.1f ms (%.1f times faster)",
      side * side, OCTAVES, lua, cc, lua / math.max(cc, 0.001))
    if hasGrid then message = message .. string.format(", kb.noiseGrid %.1f ms", gg) end
    message = message .. (same and ", numbers identical" or ", NUMBERS DIFFER") .. string.format(" (average of %d rounds)", rounds)
    -- the note of a report line is cut at 60 characters, so it is a short one
    if measuring and kb.bench("end", string.format("Lua %.1f, C %.1f, grid %.1f ms, %d rounds", lua, cc, gg, rounds)) ~= "" then
      message = message .. " (saved in the report)"
    end
    kb.toast(message)
  end
  setTimeout(step, 50)
end

kb.on("option", function(e)
  if e.id == "run" then run() end
end)
