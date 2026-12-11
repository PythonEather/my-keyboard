-- Runs once before a Lua plugin: hardening and the helpers that the JavaScript prelude gives JS plugins.

-- load() accepts text only: precompiled chunks can crash the VM
local raw_load = load
load = function(chunk, name, _, env)
    if env == nil then env = _ENV end
    return raw_load(chunk, name or "=load", "t", env)
end

-- print goes to the Script log
print = function(...)
    local n = select("#", ...)
    local parts = {}
    for i = 1, n do parts[i] = tostring((select(i, ...))) end
    kb.log(table.concat(parts, "\t"))
end

-- storage keeps Lua values (kb.storage.get returns the stored JSON text, the JS prelude parses it, so does this)
do
    local storage = kb.storage
    if storage then
        local read, write = storage.get, storage.set
        storage.get = function(key, fallback)
            local raw = read(key)
            if raw == nil then return fallback end
            local ok, value = pcall(kb.json.decode, raw)
            if ok and value ~= nil then return value end
            return fallback
        end
        storage.set = function(key, value) write(key, kb.json.encode(value)) end
    end
end

-- require("lib.maze") or require("lib/maze.lua"): other .lua files from the plugin's folder or .zip
do
    local modules, loading = {}, {}
    local asset = kb.asset
    local function normalize(path)
        local out = {}
        for part in string.gmatch(path, "[^/]+") do
            if part == ".." then
                if #out == 0 then error("require: \"" .. path .. "\" leaves the plugin folder", 3) end
                out[#out] = nil
            elseif part ~= "." then
                out[#out + 1] = part
            end
        end
        return table.concat(out, "/")
    end
    function require(name)
        name = tostring(name)
        local base = name
        if not string.find(name, "/", 1, true) and not string.find(name, "%.lua$") then
            base = string.gsub(name, "%.", "/")
        end
        base = normalize(base)
        local tried = { base, base .. ".lua", base .. "/init.lua" }
        for _, path in ipairs(tried) do
            if modules[path] ~= nil then return modules[path] end
            if loading[path] then error("require: \"" .. path .. "\" requires itself (circular require)", 2) end
            local source = asset and asset(path)
            if type(source) == "string" and string.sub(source, 1, 5) ~= "data:" then
                loading[path] = true
                local chunk, message = raw_load(source, "=" .. path, "t", _ENV)
                if not chunk then loading[path] = nil; error(message, 0) end
                local ok, result = pcall(chunk, name, path)
                loading[path] = nil
                if not ok then error(result, 0) end
                if result == nil then result = true end
                modules[path] = result
                return result
            end
        end
        error("require: no file \"" .. base .. "\" in the plugin (looked for " .. table.concat(tried, ", ") .. ")", 2)
    end
end

-- Time-sliced jobs (12.1.0 beta 20). A Lua call runs on the keyboard's main thread, so while a long loop runs nothing on the screen moves
-- and no key reacts. kb.slice runs a long job in short pieces: the job calls kb.pause() inside its loop, and when the piece has used its
-- time, the job stops there and goes on in the next timer tick, after the keyboard has drawn a frame.
--   local job = kb.slice(function()
--       for i = 1, #tiles do
--           sendTile(tiles[i])
--           kb.pause()                 -- stops here only when this piece has used its time
--       end
--   end, { budget = 6, every = 12, onDone = function() print("loaded") end, onError = function(message) print(message) end })
--   job.cancel(); job.status()          -- "running", "done", "failed" or "cancelled"; job.stats() -> { ticks, spentMs, worstMs }
-- budget: milliseconds of work in one piece (default 6, from 1 to 40). every: milliseconds from the end of one piece to the start of the
-- next (default 12). The first piece starts in a timer tick, not inside the call to kb.slice. Without onError, an error in the job is
-- raised from the timer, so it shows in the Script log like any other. Do not call kb.pause inside table.sort or string.gsub callbacks
-- or inside a coroutine of your own: Lua cannot stop there.
do
    local clock = kb.clock or (kb.util and kb.util.now)
    local create, resume, status, running, yield = coroutine.create, coroutine.resume, coroutine.status, coroutine.running, coroutine.yield
    local current = nil   -- the job whose piece is running now

    local function clamp(value, low, high, fallback)
        value = tonumber(value)
        if value == nil or value ~= value then return fallback end
        if value < low then return low end
        if value > high then return high end
        return value
    end

    -- true when the piece that is running has used its time (false outside a kb.slice job)
    function kb.over()
        local job = current
        return job ~= nil and clock() >= job.deadline
    end

    -- milliseconds left in the piece that is running; nil outside a kb.slice job
    function kb.budgetLeft()
        local job = current
        if not job then return nil end
        local left = job.deadline - clock()
        if left > 0 then return left end
        return 0
    end

    -- inside a kb.slice job: stops the job here when its piece has used its time; goes on in the next tick. Does nothing otherwise
    function kb.pause()
        local job = current
        if job and clock() >= job.deadline and running() == job.co then yield() end
    end

    function kb.slice(fn, opts)
        if type(fn) ~= "function" then error("kb.slice: a function is required", 2) end
        if not clock then error("kb.slice: no clock in this keyboard", 2) end
        opts = opts or {}
        local job = {
            co = create(fn),
            budget = clamp(opts.budget, 1, 40, 6),
            every = clamp(opts.every, 0, 5000, 12),
            state = "running",
            ticks = 0, spent = 0, worst = 0, deadline = 0,
        }
        local timer
        local function tick()
            timer = nil
            if job.state ~= "running" then return end
            local started = clock()
            job.deadline = started + job.budget
            local outer = current
            current = job
            local ok, err = resume(job.co)
            current = outer
            local took = clock() - started
            job.ticks = job.ticks + 1
            job.spent = job.spent + took
            if took > job.worst then job.worst = took end
            if job.state ~= "running" then return end   -- the job cancelled itself
            if not ok then
                job.state = "failed"
                if opts.onError then opts.onError(err) else error(err, 0) end
                return
            end
            if status(job.co) == "dead" then
                job.state = "done"
                if opts.onDone then opts.onDone() end
                return
            end
            if opts.onTick then opts.onTick(job.ticks) end
            if job.state == "running" then timer = setTimeout(tick, job.every) end
        end
        timer = setTimeout(tick, 0)
        local handle = {}
        function handle.cancel()
            if job.state ~= "running" then return end
            job.state = "cancelled"
            if timer and clearTimeout then clearTimeout(timer) end
            timer = nil
        end
        function handle.status() return job.state end
        function handle.stats() return { ticks = job.ticks, spentMs = job.spent, worstMs = job.worst } end
        return handle
    end
end

-- 12.1.0 beta 74: kb.ui, the in-game controls. Drawn into a retained group, so a redraw never restarts the 3D scene.
do
    local Kit = {}
    Kit.__index = Kit
    local function clamp(v) return v < -1 and -1 or (v > 1 and 1 or v) end
    local function add(kit, kind, id, o)
        local c = { kind = kind, id = id, x = o.x or 0, y = o.y or 0, w = o.w, h = o.h, r = o.r or 36, label = o.label or "",
            max = o.max or 100, press = o.press, vx = 0, vy = 0, value = 0 }
        if kind == "stick" or kind == "button" or kind == "gauge" then c.w, c.h = c.r * 2, c.r * 2
        else c.w, c.h = c.w or (kind == "slider" and 150 or 56), c.h or (kind == "slider" and 52 or 92) end
        kit.list[#kit.list + 1] = c
        kit.byId[id] = c
        return kit
    end
    for _, kind in ipairs({ "button", "pedal", "stick", "slider", "gauge" }) do
        Kit[kind] = function(kit, id, o) return add(kit, kind, id, o or {}) end
    end
    -- a negative x or y counts from the right or bottom edge
    local function corner(c, size)
        return c.x < 0 and size.width + c.x - c.w or c.x, c.y < 0 and size.height + c.y - c.h or c.y
    end
    function Kit:draw()
        if not self.running then return end
        local size, out = kb.keyboardSize(), {}
        local function put(t) out[#out + 1] = t end
        local function text(x, y, s, n) put({ type = "text", x = x, y = y, text = s, size = n or 12, center = true, bold = true, color = "#FFFFFF" }) end
        for _, c in ipairs(self.list) do
            local x, y = corner(c, size)
            local cx, cy = x + c.w / 2, y + c.h / 2
            local back = c.finger and "#B0FFFFFF" or "#60000000"
            if c.kind == "button" or c.kind == "stick" or c.kind == "gauge" then
                put({ type = "circle", x = x, y = y, w = c.w, h = c.h, color = c.kind == "button" and back or "#60000000" })
            else
                put({ type = "rect", x = x, y = y, w = c.w, h = c.h, radius = 12, color = c.kind == "pedal" and back or "#60000000" })
            end
            if c.kind == "stick" then
                local k = c.r * 0.45
                put({ type = "circle", x = cx + c.vx * (c.r - k) - k, y = cy + c.vy * (c.r - k) - k, w = k * 2, h = k * 2, color = "#C0FFFFFF" })
            elseif c.kind == "slider" then
                put({ type = "circle", x = cx + c.vx * (c.w / 2 - 22) - 20, y = cy - 20, w = 40, h = 40, color = "#C0FFFFFF" })
            elseif c.kind == "gauge" then
                local a = math.rad(135 + 270 * math.max(0, math.min(1, c.value / c.max)))
                put({ type = "line", x = cx, y = cy, x2 = cx + math.cos(a) * c.r * 0.85, y2 = cy + math.sin(a) * c.r * 0.85, width = 3, color = "#FF5040" })
                text(cx, cy + c.r * 0.45, math.floor(c.value + 0.5) .. " " .. c.label, 11)
            else
                text(cx, cy, c.label)
            end
        end
        kb.defineGroup(self.key, out)
    end
    local function move(c, e, size)
        local x, y = corner(c, size)
        local dx, dy = (e.x - x - c.w / 2) / (c.w / 2), (e.y - y - c.h / 2) / (c.h / 2)
        if c.kind == "slider" then c.vx = clamp(dx)
        elseif c.kind == "stick" then
            local n = math.max(1, math.sqrt(dx * dx + dy * dy))
            c.vx, c.vy = dx / n, dy / n
        end
    end
    function Kit:touch(e)
        local size, changed = kb.keyboardSize(), false
        for _, c in ipairs(self.list) do
            if c.kind ~= "gauge" then
                if e.type == "down" and not c.finger then
                    local x, y = corner(c, size)
                    if e.x >= x and e.x <= x + c.w and e.y >= y and e.y <= y + c.h then
                        c.finger, changed = e.pointer, true
                        move(c, e, size)
                        if c.press then c.press() end
                    end
                elseif c.finger == e.pointer then
                    if e.type == "move" then move(c, e, size) else c.finger, c.vx, c.vy = nil, 0, 0 end
                    changed = true
                end
            end
        end
        if changed then self:draw() end
    end
    function Kit:down(id) return self.byId[id] ~= nil and self.byId[id].finger ~= nil end
    function Kit:value(id)
        local c = self.byId[id]
        if not c then return 0, 0 end
        if c.kind == "stick" then return c.vx, c.vy end
        if c.kind == "slider" then return c.vx end
        if c.kind == "gauge" then return c.value end
        return c.finger and 1 or 0
    end
    function Kit:set(id, v)
        local c = self.byId[id]
        if c and math.floor(c.value + 0.5) ~= math.floor(v + 0.5) then c.value = v; self:draw() else if c then c.value = v end end
    end
    function Kit:layer() return { type = "group", key = self.key } end
    function Kit:start()
        self.running = true
        if not self.listening then
            self.listening = true
            kb.on("touch", function(e) if self.running then self:touch(e) end end)
        end
        kb.captureTouches(true)
        self:draw()
        kb.log("ui: " .. #self.list .. " controls")
    end
    function Kit:stop()
        self.running = false
        for _, c in ipairs(self.list) do c.finger, c.vx, c.vy = nil, 0, 0 end
        kb.captureTouches(false)
        kb.removeGroup(self.key)
    end
    kb.ui = { new = function(key) return setmetatable({ key = key or "ui", list = {}, byId = {} }, Kit) end }
end

-- Pathfinding (12.1.0 beta 76): A* on a grid or on waypoints. There is no navmesh: you say which cells are blocked or which nodes are linked.
--   local grid = kb.path.grid({ width = 64, height = 64, cell = 2, x = -64, z = -64 })   -- cells of 2 units, the corner at (-64, -64)
--   grid:blockRect(10, 10, 20, 14)               -- a wall; grid:block(x, z) for one cell; grid:cost(x, z, 4) makes a cell cost 4 times as much
--   local path, err = grid:find(sx, sz, ex, ez)  -- path = { {x=, z=}, ... , length = , expanded = , ms = } or nil and "no path"
--   grid:free()
--   local graph = kb.path.graph()
--   local a, b = graph:node(0, 0, 0), graph:node(10, 0, 0); graph:link(a, b)
--   local route = graph:find(a, b)               -- { {id=, x=, y=, z=}, ... , length = } or nil and "no path"
-- The path starts at your start point and ends at your goal. A start or goal on a blocked cell moves to the nearest free cell within
-- `radius` cells (default 2). Options of find: smooth (default true), radius, maxNodes (default 20000, the search stops with "limit").
do
    local gridNew, gridBlock, gridRect, gridCost, gridBlocked, gridFind = kb.pathGrid, kb.pathBlock, kb.pathBlockRect, kb.pathCost, kb.pathBlocked, kb.pathFind
    local graphNew, graphNode, graphLink, graphNearest, graphPos, graphFind, release = kb.pathGraph, kb.pathNode, kb.pathLink, kb.pathNearest, kb.pathNodePos, kb.pathFindGraph, kb.pathFree
    if gridNew then
        local Grid, Graph = {}, {}
        Grid.__index = Grid
        Graph.__index = Graph

        function Grid:block(x, z, on) gridBlock(self.id, x, z, on ~= false) end
        function Grid:blockRect(x1, z1, x2, z2, on) return gridRect(self.id, x1, z1, x2, z2, on ~= false) end
        function Grid:cost(x, z, c) gridCost(self.id, x, z, c) end
        function Grid:isBlocked(x, z) return gridBlocked(self.id, x, z) end
        function Grid:free() release(self.id) end
        -- grid:fill(function(cx, cz, x, z) return true end) blocks every cell the function answers true for (x, z is the cell centre)
        function Grid:fill(test)
            local n = 0
            for cz = 0, self.height - 1 do
                for cx = 0, self.width - 1 do
                    local x, z = self.x + (cx + 0.5) * self.cell, self.z + (cz + 0.5) * self.cell
                    if test(cx, cz, x, z) then gridBlock(self.id, x, z, true); n = n + 1 end
                end
            end
            return n
        end
        -- grid:find(sx, sz, ex, ez, opts) or grid:find({ x =, z = }, { x =, z = }, opts)
        function Grid:find(sx, sz, ex, ez, opts)
            if type(sx) == "table" then sx, sz, ex, ez, opts = sx.x, sx.z, sz.x, sz.z, ex end
            local r = gridFind(self.id, sx, sz, ex, ez, opts)
            if r.error then return nil, r.error end
            local flat, out = r.points, { length = r.length, expanded = r.expanded, ms = r.ms }
            for i = 1, #flat, 2 do out[#out + 1] = { x = flat[i], z = flat[i + 1] } end
            return out
        end

        function Graph:node(x, y, z) return graphNode(self.id, x, y, z or 0) end
        function Graph:link(a, b, factor) graphLink(self.id, a, b, factor or 1) end
        function Graph:unlink(a, b) graphLink(self.id, a, b, false) end
        function Graph:nearest(x, y, z) return graphNearest(self.id, x, y, z or 0) end
        function Graph:pos(node)
            local p = graphPos(self.id, node)
            if p then return p[1], p[2], p[3] end
        end
        function Graph:free() release(self.id) end
        function Graph:find(from, to, opts)
            local r = graphFind(self.id, from, to, opts)
            if r.error then return nil, r.error end
            local out = { length = r.length, expanded = r.expanded, ms = r.ms }
            for i, id in ipairs(r.nodes) do
                local p = graphPos(self.id, id)
                out[i] = { id = id, x = p[1], y = p[2], z = p[3] }
            end
            return out
        end

        kb.path = {
            grid = function(o)
                o = o or {}
                local id = gridNew(o)
                return setmetatable({ id = id, width = o.width, height = o.height, cell = o.cell or 1, x = o.x or 0, z = o.z or 0 }, Grid)
            end,
            graph = function() return setmetatable({ id = graphNew() }, Graph) end
        }
    end
end

-- Save data (12.1.0 beta 76): named save slots and high scores, the same as kb.saves of JavaScript plugins, and in the same format.
--   kb.saves.save("run1", { level = 3, hp = 40 }, "Level 3")      kb.saves.load("run1", fallback)      kb.saves.has / remove / list
--   kb.saves.highScore("maze", 4200, { name = "Ann", max = 10, lower = false }) -> place 1..max, or 0     kb.saves.highScores("maze")
--   kb.saves.exportText() / importText(text, { overwrite = "newer" | true | false }) / share() / copy()
-- A slot or board name is 1 to 40 letters, digits, space, . _ -. A value is up to about 256 KB and a plugin has at most 100 slots and boards.
-- The host keeps them in a separate file that Android's backup includes, so progress can survive a reinstall.
do
    local n = kb.saves
    if n and n.rawGet and not n.load then
        local function decode(text) return kb.json.decode(text) end   -- looked up at call time: kb.json is installed by the bridge
        local function encode(value) return kb.json.encode(value) end
        local now = n.now
        local rawGet, rawSet, rawRemove, rawKeys = n.rawGet, n.rawSet, n.rawRemove, n.rawKeys
        local SLOT, SCORE = "slot.", "hs."

        local function check(name, what)
            if type(name) ~= "string" or #name < 1 or #name > 40 or string.find(name, "[^%w_%. %-]") then
                error("saves: bad " .. what .. " name \"" .. tostring(name) .. "\" (1-40 letters, digits, space, . _ -)", 3)
            end
            return name
        end
        local function read(key)
            local raw = rawGet(key)
            if raw == nil then return nil end
            local ok, value = pcall(decode, raw)
            if ok then return value end
            return nil
        end
        local function write(key, value) rawSet(key, encode(value)) end
        local function keysWith(prefix)
            local out = {}
            for _, key in ipairs(rawKeys() or {}) do
                if string.sub(key, 1, #prefix) == prefix then out[#out + 1] = string.sub(key, #prefix + 1) end
            end
            return out
        end

        local saves = {}
        function saves.save(slot, data, title)
            check(slot, "slot")
            write(SLOT .. slot, { v = 1, at = now(), title = title == nil and slot or tostring(title), data = data })
            return true
        end
        function saves.load(slot, fallback)
            check(slot, "slot")
            local o = read(SLOT .. slot)
            if type(o) == "table" and o.v == 1 and o.data ~= nil then return o.data end
            return fallback
        end
        function saves.has(slot) check(slot, "slot"); return rawGet(SLOT .. slot) ~= nil end
        function saves.remove(slot) check(slot, "slot"); rawRemove(SLOT .. slot); return true end
        -- { { slot =, title =, at =, bytes = }, ... } newest first
        function saves.list()
            local out = {}
            for _, name in ipairs(keysWith(SLOT)) do
                local raw = rawGet(SLOT .. name)
                local ok, o = pcall(decode, raw or "null")
                if ok and type(o) == "table" and o.v == 1 then out[#out + 1] = { slot = name, title = o.title, at = o.at, bytes = #raw } end
            end
            table.sort(out, function(a, b) return (a.at or 0) > (b.at or 0) end)
            return out
        end

        function saves.highScore(board, score, o)
            check(board, "board")
            o = o or {}
            if type(score) ~= "number" or score ~= score then error("saves.highScore: score must be a number", 2) end
            local max = math.max(1, math.min(100, math.floor(tonumber(o.max) or 10)))
            local lower = o.lower and true or false
            local list = read(SCORE .. board)
            if type(list) ~= "table" then list = {} end
            local entry = { score = score, name = o.name == nil and "" or string.sub(tostring(o.name), 1, 40), at = now() }
            local place = #list + 1
            for i = 1, #list do
                if (lower and score < list[i].score) or (not lower and score > list[i].score) then place = i; break end
            end
            if place > max then return 0 end
            table.insert(list, place, entry)
            while #list > max do list[#list] = nil end
            write(SCORE .. board, list)
            return place
        end
        function saves.highScores(board)
            check(board, "board")
            local list = read(SCORE .. board)
            return type(list) == "table" and list or {}
        end
        function saves.clearHighScores(board) check(board, "board"); rawRemove(SCORE .. board); return true end
        function saves.boards() return keysWith(SCORE) end

        function saves.exportText()
            local out = { kb = "saves", v = 1, plugin = kb.pluginId, at = now(), slots = {}, scores = {} }
            for _, name in ipairs(keysWith(SLOT)) do out.slots[name] = rawGet(SLOT .. name) end
            for _, name in ipairs(keysWith(SCORE)) do out.scores[name] = rawGet(SCORE .. name) end
            return encode(out)
        end
        -- importText(text, { overwrite = "newer" | true | false, lower = false }) -> { slots =, boards =, skipped = }
        function saves.importText(text, o)
            o = o or {}
            local mode = o.overwrite
            if mode == nil then mode = "newer" end
            local ok, data = pcall(decode, tostring(text))
            if not ok or type(data) ~= "table" or data.kb ~= "saves" or data.v ~= 1 or type(data.slots) ~= "table" then
                error("saves.importText: this is not saves text", 2)
            end
            local res = { slots = 0, boards = 0, skipped = 0 }
            for name, raw in pairs(data.slots) do
                local fine, inc = false, nil
                if type(name) == "string" and #name >= 1 and #name <= 40 and not string.find(name, "[^%w_%. %-]") and type(raw) == "string" then
                    fine, inc = pcall(decode, raw)
                end
                if not fine or type(inc) ~= "table" or inc.v ~= 1 then
                    res.skipped = res.skipped + 1
                else
                    local cur = read(SLOT .. name)
                    if type(cur) == "table" and (mode == false or (mode == "newer" and (cur.at or 0) >= (inc.at or 0))) then
                        res.skipped = res.skipped + 1
                    else
                        rawSet(SLOT .. name, raw)
                        res.slots = res.slots + 1
                    end
                end
            end
            for board, raw in pairs(type(data.scores) == "table" and data.scores or {}) do
                local fine, list = false, nil
                if type(board) == "string" and #board >= 1 and #board <= 40 and not string.find(board, "[^%w_%. %-]") and type(raw) == "string" then
                    fine, list = pcall(decode, raw)
                end
                if not fine or type(list) ~= "table" or #list == 0 then
                    res.skipped = res.skipped + 1
                else
                    local have = read(SCORE .. board)
                    if type(have) ~= "table" then have = {} end
                    local seen, merged = {}, {}
                    for _, group in ipairs({ have, list }) do
                        for _, e in ipairs(group) do
                            local id = tostring(e.score) .. "|" .. tostring(e.name) .. "|" .. tostring(e.at)
                            if not seen[id] then seen[id] = true; merged[#merged + 1] = e end
                        end
                    end
                    local lower = o.lower and true or false
                    table.sort(merged, function(a, b) if lower then return a.score < b.score end return a.score > b.score end)
                    while #merged > 100 do merged[#merged] = nil end
                    write(SCORE .. board, merged)
                    res.boards = res.boards + 1
                end
            end
            return res
        end
        -- share needs the "launch" permission, copy needs "clipboard"
        function saves.share() return kb.share(saves.exportText()) end
        function saves.copy() kb.copy(saves.exportText()); return true end

        kb.saves = saves
    end
end
