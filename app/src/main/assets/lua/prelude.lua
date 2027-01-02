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
    -- 12.3.0 beta 57: the knobs of sticks and sliders are a group of their own inside the controls' group, so that
    -- moving one sends only the knobs again
    local function moves(c) return c.kind == "stick" or c.kind == "slider" end
    function Kit:drawKnobs()
        if not self.running then return end
        local size, out = kb.keyboardSize(), {}
        for _, c in ipairs(self.list) do
            local x, y = corner(c, size)
            local cx, cy = x + c.w / 2, y + c.h / 2
            if c.kind == "stick" then
                local k = c.r * 0.45
                out[#out + 1] = { type = "circle", x = cx + c.vx * (c.r - k) - k, y = cy + c.vy * (c.r - k) - k, w = k * 2, h = k * 2, color = "#C0FFFFFF" }
            elseif c.kind == "slider" then
                out[#out + 1] = { type = "circle", x = cx + c.vx * (c.w / 2 - 22) - 20, y = cy - 20, w = 40, h = 40, color = "#C0FFFFFF" }
            end
        end
        if #out > 0 then kb.defineGroup(self.key .. "#knobs", out) end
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
            if c.kind == "gauge" then
                local a = math.rad(135 + 270 * math.max(0, math.min(1, c.value / c.max)))
                put({ type = "line", x = cx, y = cy, x2 = cx + math.cos(a) * c.r * 0.85, y2 = cy + math.sin(a) * c.r * 0.85, width = 3, color = "#FF5040" })
                text(cx, cy + c.r * 0.45, math.floor(c.value + 0.5) .. " " .. c.label, 11)
            elseif not moves(c) then
                text(cx, cy, c.label)
            end
        end
        for _, c in ipairs(self.list) do
            if moves(c) then
                put({ type = "group", key = self.key .. "#knobs" })
                break
            end
        end
        kb.defineGroup(self.key, out)
        self:drawKnobs()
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
        local size, changed, knobs = kb.keyboardSize(), false, false
        local function mark(c) if moves(c) then knobs = true else changed = true end end
        for _, c in ipairs(self.list) do
            if c.kind ~= "gauge" then
                if e.type == "down" and not c.finger then
                    local x, y = corner(c, size)
                    if e.x >= x and e.x <= x + c.w and e.y >= y and e.y <= y + c.h then
                        c.finger = e.pointer
                        move(c, e, size)
                        mark(c)
                        if c.press then c.press() end
                    end
                elseif c.finger == e.pointer then
                    -- 12.3.0 beta 56: every finger that is down sends "move", also one that stayed put: redraw only for a change
                    if e.type == "move" then
                        local vx, vy = c.vx, c.vy
                        move(c, e, size)
                        if c.vx ~= vx or c.vy ~= vy then mark(c) end
                    else
                        c.finger, c.vx, c.vy = nil, 0, 0
                        mark(c)
                    end
                end
            end
        end
        if changed then self:draw() elseif knobs then self:drawKnobs() end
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
        kb.removeGroup(self.key .. "#knobs")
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
        -- the waypoints drawn in the Studio (Nav > Path tool): local graph, ids = kb.path.load("nav/level.json")
        kb.path.load = function(file)
            local data = kb.nav.points(file)
            local graph, ids = kb.path.graph(), {}
            for i, p in ipairs(data.points) do ids[i] = graph:node(p[1], p[2], p[3]) end
            for _, l in ipairs(data.links) do graph:link(ids[l[1]], ids[l[2]]) end
            return graph, ids
        end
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

-- 12.3.0 beta 4: kb.world2d, 2D and 2.5D worlds (tile map, units, buildings) on one gl layer; see PLUGINS.md.
-- The source is compiled on the first use: other mods pay nothing, and a fault in it cannot stop them.
do
    local source = [==[
local W2 = {}
W2.__index = W2

local CHUNK = 16
local KEEP = 160     -- chunk meshes of one kind held on the GPU at most
local BUCKET = 8     -- tiles on a side of one cell of the unit lookup
local CELL = 1
-- 12.3.0 beta 14: terrain. STEP is the height of one level in tiles (the same number as in World2dCore)
local TERRAIN, STEP, MAX_LEVEL = 14, 0.4, 6
local FOG, MINI = 15, 16

local VERT = [[
#version 300 es
in vec3 aPos;
in vec2 aUv;
in vec4 aCol;
in float aKind;
in vec4 iRect;
in vec4 iUv;
in vec4 iColor;
in float iZ;
in vec4 iExtra;
uniform vec4 uCam;
uniform vec2 uView;
uniform float uLit;
uniform vec3 uAmbient;
uniform vec4 uLightAt[8];
uniform vec4 uLightColor[8];
out highp vec2 vWorld;
out vec2 vUv;
out vec4 vCol;
out vec3 vLight;
out float vKind;
out float vSheet;
out float vAlpha;
out float vSoft;
out float vAdd;
flat out highp vec2 vBits;
void main() {
  vec2 p = aPos.xy;
  float z = aPos.z;
  vUv = aUv;
  vCol = aCol;
  vKind = aKind;
  vSheet = (aKind > 0.5 && aKind < 1.5) ? floor((aKind - 1.0) * 10.0 + 0.5) : 0.0;
  vAlpha = 1.0;
  vSoft = 0.0;
  vAdd = 0.0;
  vBits = vec2(0.0);
  bool unlit = false;
  bool window = false;
  if (iRect.z > 0.0) {
    vec2 mid = iRect.xy + iRect.zw * 0.5;
    vec2 d = (aPos.xy - 0.5) * iRect.zw;
    float cs = cos(iExtra.x);
    float sn = sin(iExtra.x);
    p = mid + vec2(d.x * cs - d.y * sn, d.x * sn + d.y * cs);
    int flags = int(iExtra.w + 0.5);
    vAlpha = iExtra.y;
    vSheet = iExtra.z;
    vSoft = float(flags & 1);
    vAdd = float((flags >> 1) & 1);
    unlit = (flags & 4) != 0;
    z = iZ;
    vUv = mix(iUv.xy, iUv.zw, aPos.xy);
    vCol = vec4(iColor.rgb, 1.0);
    vKind = iColor.a;
    if (vKind > 4.5) {
      vUv = aPos.xy;
      vBits = iUv.xy;
    }
  } else if (aKind < -2.5) {
    vKind = -1.0;
  } else if (aKind < -1.5) {
    vKind = 0.0;
    vSoft = 1.0;
    unlit = true;
  } else if (aKind < -0.5) {
    vKind = 0.0;
    window = true;
  }
  vLight = vec3(1.0);
  if (uLit > 0.5 && !unlit) {
    vec3 sum = uAmbient;
    for (int i = 0; i < 8; i++) {
      vec4 a = uLightAt[i];
      if (a.z <= 0.0) continue;
      vec2 d = p - a.xy;
      if (uLit > 1.5) d.y *= 2.0;
      float k = clamp(1.0 - length(d) / a.z, 0.0, 1.0);
      sum += uLightColor[i].rgb * (k * a.w);
    }
    vLight = min(sum, vec3(1.6));
    if (window) {
      float night = clamp((0.85 - dot(uAmbient, vec3(0.333))) * 2.5, 0.0, 1.0);
      vCol.rgb = mix(vCol.rgb, vec3(1.0, 0.82, 0.45), night);
      vLight = mix(vLight, vec3(1.0), night);
    }
  }
  vWorld = p;
  vec2 s = (p - uCam.xy) * uCam.z * 2.0 / uView;
  gl_Position = vec4(s.x, -s.y, z, 1.0);
}
]]

local FRAG = [[
#version 300 es
precision mediump float;
uniform sampler2D uAtlas;
uniform sampler2D uAtlas2;
uniform sampler2D uAtlas3;
uniform sampler2D uAtlas4;
in vec2 vUv;
in vec4 vCol;
in vec3 vLight;
in float vKind;
in float vSheet;
in float vAlpha;
in float vSoft;
in float vAdd;
flat in highp vec2 vBits;
in highp vec2 vWorld;
uniform highp float uWave;
out vec4 o;
vec4 picture() {
  if (vSheet < 0.5) return texture(uAtlas, vUv);
  if (vSheet < 1.5) return texture(uAtlas2, vUv);
  if (vSheet < 2.5) return texture(uAtlas3, vUv);
  return texture(uAtlas4, vUv);
}
void main() {
  vec4 c = vCol;
  if (vKind > 5.5) {
    if (abs(vUv.x - 0.5) + abs(vUv.y - 0.5) > 0.5) discard;
  } else if (vKind > 4.5) {
    int col = int(min(vUv.x * 5.0, 4.0));
    int row = int(min(vUv.y * 7.0, 6.0));
    int bits = int(row < 4 ? vBits.x : vBits.y);
    if (((bits >> ((row < 4 ? row : row - 4) * 5 + col)) & 1) == 0) discard;
  } else if (vKind > 3.5) {
    float d = length(vUv - 0.5) * 2.0;
    float k = max(1.0 - d, 0.0);
    c *= k * k;
  } else if (vKind > 1.5) {
    float d = length(vUv - 0.5) * 2.0;
    if (d > 1.0 || (vKind > 2.5 && d < 0.72)) discard;
  } else if (vKind > 0.5) {
    c = picture() * vCol;
  } else if (vKind < -0.5) {
    highp float wave = sin(vWorld.x * 0.09 + uWave * 2.0) * sin(vWorld.y * 0.13 - uWave);
    c.rgb += wave * 0.06 + step(0.8, wave) * 0.14;
  }
  c.rgb *= vLight;
  if (vSoft > 0.5) {
    c *= vAlpha;
    if (c.a < 0.004) discard;
    if (vAdd > 0.5) c.a = 0.0;
  } else if (c.a < 0.5) discard;
  o = c;
}
]]

local colors = {}
local function rgb(text)
    local c = colors[text]
    if not c then
        c = { (tonumber(text:sub(2, 3), 16) or 255) / 255, (tonumber(text:sub(4, 5), 16) or 255) / 255, (tonumber(text:sub(6, 7), 16) or 255) / 255 }
        colors[text] = c
    end
    return c
end

local function clamp(v, lo, hi) if v < lo then return lo elseif v > hi then return hi end return v end

-- 5 x 7 letters as dots: { rows 1-4, rows 5-7 }
local FONT = {
    ["0"]={714286,14899}, ["1"]={135364,14468}, ["2"]={279086,31812}, ["3"]={266527,14896}, ["4"]={305544,8479}, ["5"]={539711,14896},
    ["6"]={492620,14897}, ["7"]={139807,2114}, ["8"]={476718,14897}, ["9"]={1001006,6416}, ["A"]={1033774,17969}, ["B"]={509487,15921},
    ["C"]={34350,14881}, ["D"]={574759,7473}, ["E"]={492607,31777}, ["F"]={492607,1057}, ["G"]={951854,31281}, ["H"]={1033777,17969},
    ["I"]={135310,14468}, ["J"]={270620,6440}, ["K"]={103729,17701}, ["L"]={33825,31777}, ["M"]={710513,17969}, ["N"]={708145,17977},
    ["O"]={575022,14897}, ["P"]={509487,1057}, ["Q"]={575022,22837}, ["R"]={509487,17701}, ["S"]={459838,15888}, ["T"]={135327,4228},
    ["U"]={575025,14897}, ["V"]={575025,4433}, ["W"]={706097,10933}, ["X"]={141873,17962}, ["Y"]={345649,4228}, ["Z"]={139807,31778},
    ["-"]={1015808,0}, ["+"]={1020032,132}, ["."]={0,6336}, [","]={0,2182}, [":"]={6336,198}, ["!"]={135300,4100},
    ["?"]={279086,4100}, ["/"]={139776,34}, ["%"]={139875,25378}, ["("]={67720,8322}, [")"]={270466,2184}, ["#"]={359754,10591},
    ["'"]={2182,0}, ["="]={31744,31}, ["*"]={480384,149},
}

-- a batch: flat lists that become one mesh; reused between frames to make less garbage
local function batch() return { p = {}, u = {}, c = {}, k = {}, i = {}, n = 0 } end

-- corners go top-left, top-right, bottom-right, bottom-left
local function quad(b, x1, y1, z1, x2, y2, z2, x3, y3, z3, x4, y4, z4, color, shade, kind, u0, v0, u1, v1, alpha)
    local n, p, u, c, k, ix = b.n, b.p, b.u, b.c, b.k, b.i
    local a = n * 12
    p[a + 1], p[a + 2], p[a + 3], p[a + 4], p[a + 5], p[a + 6] = x1, y1, z1, x2, y2, z2
    p[a + 7], p[a + 8], p[a + 9], p[a + 10], p[a + 11], p[a + 12] = x3, y3, z3, x4, y4, z4
    a = n * 8
    u0, v0, u1, v1 = u0 or 0, v0 or 1, u1 or 1, v1 or 0
    u[a + 1], u[a + 2], u[a + 3], u[a + 4] = u0, v0, u1, v0
    u[a + 5], u[a + 6], u[a + 7], u[a + 8] = u1, v1, u0, v1
    local r, g, bl = color[1] * shade, color[2] * shade, color[3] * shade
    a = n * 16
    for j = 0, 12, 4 do c[a + j + 1], c[a + j + 2], c[a + j + 3], c[a + j + 4] = r, g, bl, alpha or 1 end
    a = n * 4
    k[a + 1], k[a + 2], k[a + 3], k[a + 4] = kind, kind, kind, kind
    local at, v = n * 6, n * 4
    ix[at + 1], ix[at + 2], ix[at + 3], ix[at + 4], ix[at + 5], ix[at + 6] = v, v + 1, v + 2, v, v + 2, v + 3
    b.n = n + 1
end

local function rect(b, x0, y0, x1, y1, z, color, kind, u0, v0, u1, v1)
    quad(b, x0, y0, z, x1, y0, z, x1, y1, z, x0, y1, z, color, 1, kind, u0, v0, u1, v1)
end

local function trim(t, length) for i = #t, length + 1, -1 do t[i] = nil end end

local WHITE = { 1, 1, 1 }

local function mesh(b)
    if b.n == 0 then rect(b, 0, 0, 0, 0, 0, WHITE, 0) end   -- the host refuses an empty mesh
    local n = b.n
    trim(b.p, n * 12); trim(b.u, n * 8); trim(b.c, n * 16); trim(b.k, n * 4); trim(b.i, n * 6)
    return { attribs = { aPos = { size = 3, data = b.p }, aUv = { size = 2, data = b.u },
        aCol = { size = 4, data = b.c }, aKind = { size = 1, data = b.k } }, indices = b.i }
end

-- projection: tile units <-> world pixels
function W2:project(tx, ty)
    local t = self.tile
    if self.mode == "iso" then return (tx - ty) * t, (tx + ty) * t * 0.5 end
    return tx * t, ty * t
end

function W2:unproject(px, py)
    local t = self.tile
    if self.mode == "iso" then
        local a, b = px / t, py * 2 / t
        return (a + b) * 0.5, (b - a) * 0.5
    end
    return px / t, py / t
end

function W2:depth(tx, ty)
    local k = self.mode == "iso" and (tx + ty) / (self.width + self.height) or ty / self.height
    return 0.6 - 1.2 * k
end

function W2:toScreen(tx, ty)
    local px, py = self:project(tx, ty)
    if self.top > 0 then py = py - self:groundAt(tx, ty) * self.tile end
    return (px - self.camx) * self.zoom + self.vw * 0.5, (py - self.camy) * self.zoom + self.vh * 0.5
end

function W2:toTile(sx, sy)
    -- the highest ground under the finger wins
    for level = self.top, 1, -1 do
        local tx, ty = self:unproject((sx - self.vw * 0.5) / self.zoom + self.camx,
            (sy - self.vh * 0.5) / self.zoom + self.camy + level * STEP * self.tile)
        if self:level(math.floor(tx), math.floor(ty)) == level then return tx, ty end
    end
    return self:unproject((sx - self.vw * 0.5) / self.zoom + self.camx, (sy - self.vh * 0.5) / self.zoom + self.camy)
end

-- camera
function W2:camera(px, py, zoom)
    local t, w, h = self.tile, self.width, self.height
    self.zoom = clamp(zoom or self.zoom, self.minZoom, self.maxZoom)
    if self.mode == "iso" then
        self.camx, self.camy = clamp(px, -h * t, w * t), clamp(py, 0, (w + h) * t * 0.5)
    else
        self.camx, self.camy = clamp(px, 0, w * t), clamp(py, 0, h * t)
    end
    self.moved = true
end

function W2:centerOn(tx, ty)
    local px, py = self:project(tx, ty)
    self:camera(px, py)
end

function W2:resize(w, h) self.vw, self.vh, self.moved, self.miniStale = w, h, true, true end

-- light: the whole world is lit by ambient plus the 8 lights nearest the camera
function W2:isLit()
    local a = self.dark
    return #self.lights > 0 or a[1] < 1 or a[2] < 1 or a[3] < 1
end

function W2:uniforms()
    local u = { uCam = { self.camx, self.camy, self.zoom, 0 }, uView = { self.vw, self.vh }, uLit = 0, uAmbient = self.dark }
    if self.wetCount > 0 then u.uWave = (kb.clock() / 1000) % (2 * math.pi) end
    if not self:isLit() then return u end
    u.uLit = self.mode == "iso" and 2 or 1
    local near = self.lights
    if #near > 8 then
        near = {}
        for i, l in ipairs(self.lights) do
            local px, py = self:project(l.x, l.y)
            near[i] = l
            l.far = (px - self.camx) ^ 2 + (py - self.camy) ^ 2
        end
        table.sort(near, function(a, b) return a.far < b.far end)
    end
    local at, color = {}, {}
    for i = 1, 8 do
        local l, j = near[i], (i - 1) * 4
        if l then
            local px, py = self:project(l.x, l.y)
            local c = rgb(l.color or "#FFD9A0")
            at[j + 1], at[j + 2], at[j + 3], at[j + 4] = px, py - ((l.lift or 0) + self:groundAt(l.x, l.y)) * self.tile, (l.radius or 4) * self.tile, l.strength or 1
            color[j + 1], color[j + 2], color[j + 3], color[j + 4] = c[1], c[2], c[3], 1
        else
            at[j + 1], at[j + 2], at[j + 3], at[j + 4] = 0, 0, 0, 0
            color[j + 1], color[j + 2], color[j + 3], color[j + 4] = 0, 0, 0, 0
        end
    end
    u.uLightAt, u.uLightColor = at, color
    return u
end

-- ambient("#404A70") darkens the world, ambient() is daylight again
function W2:ambient(color)
    local c = color and rgb(color) or WHITE
    self.dark = { c[1], c[2], c[3] }
    self.relight = true
end

-- light({ x, y, radius = 4 (tiles), color, strength = 1, lift, life }); change its fields any time
function W2:light(o)
    local l = {}
    for k, v in pairs(o or {}) do l[k] = v end
    l.x, l.y = l.x or 0, l.y or 0
    self.lights[#self.lights + 1] = l
    if l.life then self.timed[#self.timed + 1] = { light = l, age = 0, life = l.life, strength = l.strength or 1 } end
    self.relight = true
    return l
end

function W2:removeLight(l)
    for i, other in ipairs(self.lights) do
        if other == l then
            table.remove(self.lights, i)
            l.dead, self.relight = true, true
            return true
        end
    end
    return false
end

local function texture(src) return src and { src = src, filter = "nearest" } or "" end

function W2:element()
    local s = self.sheets
    return { type = "gl", id = self.layer, tiles = self.layer, vert = VERT, frag = FRAG, depth = true, fps = self.fps,
        scale = self.scale, clear = self.clear, uniforms = self:uniforms(),
        textures = { uAtlas = texture(self.atlas), uAtlas2 = texture(s[1] and s[1].src),
            uAtlas3 = texture(s[2] and s[2].src), uAtlas4 = texture(s[3] and s[3].src) } }
end

-- map
function W2:inside(x, y) return x >= 0 and y >= 0 and x < self.width and y < self.height end

local AROUND = { { 1, 0 }, { -1, 0 }, { 0, 1 }, { 0, -1 }, { 1, 1 }, { 1, -1 }, { -1, 1 }, { -1, -1 } }

function W2:level(x, y)
    if not self:inside(x, y) then return 0 end
    return self.levels[y * self.width + x] or 0
end

-- what blocks a cell: block(), a building, water, or the foot of a cliff (a neighbour 2 or more levels higher)
function W2:refresh(x, y)
    if not self:inside(x, y) then return end
    local cell = y * self.width + x
    local on = self.hard[cell] or self.ground[cell] == "water"
    if not on and self.top >= 2 then
        local mine = self:level(x, y)
        for _, d in ipairs(AROUND) do
            if self:level(x + d[1], y + d[2]) - mine >= 2 then on = true break end
        end
    end
    on = on and true or false
    if (self.solid[cell] or false) == on then return end
    self.solid[cell] = on or nil
    self.mapVersion = self.mapVersion + 1
    self:push(CELL, cell, on and 1 or 0)
    if self.outn > 20000 then self:flush() end
    self.grid:block(x + 0.5, y + 0.5, on)
end

function W2:redraw(x, y)
    if self:inside(x, y) then
        self.dirtyChunks[(y // CHUNK) * self.across + x // CHUNK] = true
        self.miniStale = true
    end
end

-- road, water or level of a cell changed: its neighbours look different too
function W2:terrain(x, y)
    local cell = y * self.width + x
    local wet = self.ground[cell] == "water" or self.under[cell] == "water"
    if wet ~= (self.wet[cell] or false) then
        self.wet[cell] = wet or nil
        self.wetCount = self.wetCount + (wet and 1 or -1)
    end
    self:push(TERRAIN, cell, self.levels[cell] or 0, self.ground[cell] == "road" and 1 or 0)
    self:redraw(x, y)
    self:refresh(x, y)
    for i, d in ipairs(AROUND) do
        if i <= 4 then self:redraw(x + d[1], y + d[2]) end
        self:refresh(x + d[1], y + d[2])
    end
    self.dirty = true
    if self.outn > 20000 then self:flush() end
end

-- value: "#RRGGBB", a picture cell number, "water" or "road"
function W2:setTile(x, y, value)
    if not self:inside(x, y) then return end
    local cell = y * self.width + x
    local old = self.ground[cell]
    if value == "road" then
        if old ~= "road" then self.under[cell] = old end
    else
        self.under[cell] = nil
    end
    self.ground[cell] = value
    if value == "road" or value == "water" or old == "road" or old == "water" then self:terrain(x, y)
    else self:redraw(x, y) end
end

-- takes a road away again and puts back what was under it
function W2:removeRoad(x, y)
    if self:inside(x, y) and self.ground[y * self.width + x] == "road" then
        self:setTile(x, y, self.under[y * self.width + x] or self.grass)
    end
end

-- road(x1, y1, x2, y2): along x, then along y
function W2:road(x1, y1, x2, y2)
    for x = math.min(x1, x2), math.max(x1, x2) do self:setTile(x, y1, "road") end
    for y = math.min(y1, y2), math.max(y1, y2) do self:setTile(x2, y, "road") end
end

function W2:setLevel(x, y, level)
    if not self:inside(x, y) then return end
    level = clamp(math.floor(level), 0, MAX_LEVEL)
    local cell = y * self.width + x
    if (self.levels[cell] or 0) == level then return end
    self.levels[cell] = level > 0 and level or nil
    self.top = math.max(self.top, level)
    self:terrain(x, y)
    -- buildings stand on the ground, so their chunk is drawn again
    local chunk = (y // CHUNK) * self.across + x // CHUNK
    for index in pairs(self.cells) do
        if index == chunk then self.dirtyBuildings[index] = true end
    end
    self.cullDirty, self.moved = true, true
end

-- a round hill that units can walk up: one level at a time
function W2:hill(cx, cy, radius, level)
    level = clamp(math.floor(level or 2), 1, MAX_LEVEL)
    radius = math.max(radius or 0, level * 1.6)
    local r = math.ceil(radius)
    for y = cy - r, cy + r do
        for x = cx - r, cx + r do
            local far = math.sqrt((x - cx) ^ 2 + (y - cy) ^ 2)
            local l = math.floor(level * (1 - far / radius) + 0.5)
            if l > self:level(x, y) then self:setLevel(x, y, l) end
        end
    end
end

-- a flat block of ground; 2 levels or more has cliffs that units cannot climb
function W2:plateau(x, y, w, h, level)
    for cy = y, y + h - 1 do
        for cx = x, x + w - 1 do self:setLevel(cx, cy, level) end
    end
end

-- height of the ground at a point, in tiles
function W2:groundAt(tx, ty)
    if self.top == 0 then return 0 end
    local cx, cy = clamp(tx - 0.5, 0, self.width - 1), clamp(ty - 0.5, 0, self.height - 1)
    local x0, y0 = math.floor(cx), math.floor(cy)
    local x1, y1 = math.min(x0 + 1, self.width - 1), math.min(y0 + 1, self.height - 1)
    local fx, fy = cx - x0, cy - y0
    local north = self:level(x0, y0) * (1 - fx) + self:level(x1, y0) * fx
    local south = self:level(x0, y1) * (1 - fx) + self:level(x1, y1) * fx
    return (north * (1 - fy) + south * fy) * STEP
end

-- how much farther than a unit the raised ground of the same row is drawn
function W2:bias()
    if self.mode == "iso" then return 1.2 / (self.width + self.height) end
    return 0.96 / self.height
end

function W2:block(x, y, on)
    if not self:inside(x, y) then return end
    self.hard[y * self.width + x] = on ~= false or nil
    self:refresh(x, y)
end

function W2:blocked(x, y) return not self:inside(x, y) or self.solid[y * self.width + x] == true end

-- fill(function(x, y) return tileValue, isBlocked end)
function W2:fill(rule)
    for y = 0, self.height - 1 do
        for x = 0, self.width - 1 do
            local value, solid = rule(x, y)
            self:setTile(x, y, value)
            if solid then self:block(x, y, true) end
        end
    end
end

-- picture cell of a sheet (1 = top left, counting along the rows); sheet 1 is the atlas
function W2:uv(cell, sheet)
    local cols, rows = self.cols, self.rows
    local extra = sheet and self.sheets[sheet - 1]
    if extra then cols, rows = extra.cols or 8, extra.rows or 8 end
    local i = math.floor(cell) - 1
    local col, row, e = i % cols, i // cols, 0.002
    return (col + e) / cols, 1 - (row + e) / rows, (col + 1 - e) / cols, 1 - (row + 1 - e) / rows
end

-- true when a building is drawn as a picture
function W2:pictured(b)
    if not b.sprite then return false end
    local sheet = b.sheet or 1
    if sheet == 1 then return self.atlas ~= nil end
    return self.sheets[sheet - 1] ~= nil
end

local WATER, FOAM, ASPHALT, DECK, PAINT = rgb("#2C6FB3"), rgb("#BFE4F5"), rgb("#565B63"), rgb("#8C6E4F"), rgb("#E8D36A")
local EARTH, ROCK, DARK, LIGHT = rgb("#86653F"), rgb("#77716A"), rgb("#1E2418"), rgb("#B9D58A")

-- a corner of the map at a given level: screen position and depth
function W2:corner(tx, ty, level, high)
    local px, py = self:project(tx, ty)
    return px, py - level * STEP * self.tile, high and self:depth(tx, ty) + self:bias() or 0.95
end

-- a flat piece of one cell, u and v from 0 to 1
function W2:piece(b, x, y, level, u0, v0, u1, v1, color, over, shade, kind)
    local high = level > 0
    local ax, ay, az = self:corner(x + u0, y + v0, level, high)
    local bx, by, bz = self:corner(x + u1, y + v0, level, high)
    local cx, cy, cz = self:corner(x + u1, y + v1, level, high)
    local dx, dy, dz = self:corner(x + u0, y + v1, level, high)
    over = over or 0
    quad(b, ax, ay, az - over, bx, by, bz - over, cx, cy, cz - over, dx, dy, dz - over, color, shade or 1, kind or 0)
end

function W2:isRoad(x, y) return self:inside(x, y) and self.ground[y * self.width + x] == "road" end

function W2:isWet(x, y) return not self:inside(x, y) or self.wet[y * self.width + x] == true end

-- the wall under a raised cell, along one of its near edges
function W2:face(b, x1, y1, x2, y2, level, low, shade)
    local ax, ay, az = self:corner(x1, y1, level, true)
    local bx, by, bz = self:corner(x2, y2, level, true)
    local drop = (level - low) * STEP * self.tile
    quad(b, ax, ay, az, bx, by, bz, bx, by + drop, bz, ax, ay + drop, az, level - low >= 2 and ROCK or EARTH, shade, 0)
    quad(b, ax, ay, az - 0.0005, bx, by, bz - 0.0005, bx, by + 2, bz - 0.0005, ax, ay + 2, az - 0.0005, LIGHT, shade, 0)
end

function W2:drawCell(b, x, y)
    local cell = y * self.width + x
    local value = self.ground[cell] or self.base or "#3B7A3B"
    local level = self.levels[cell] or 0
    local base = value == "road" and (self.under[cell] or self.grass) or value
    if base == "water" then
        self:piece(b, x, y, level, 0, 0, 1, 1, WATER, 0, 1, -3)
        -- foam where the water meets land
        if not self:isWet(x, y - 1) then self:piece(b, x, y, level, 0, 0, 1, 0.1, FOAM, 0.0006) end
        if not self:isWet(x, y + 1) then self:piece(b, x, y, level, 0, 0.9, 1, 1, FOAM, 0.0006) end
        if not self:isWet(x - 1, y) then self:piece(b, x, y, level, 0, 0, 0.1, 1, FOAM, 0.0006) end
        if not self:isWet(x + 1, y) then self:piece(b, x, y, level, 0.9, 0, 1, 1, FOAM, 0.0006) end
    elseif type(base) == "number" and self.atlas then
        local high = level > 0
        local ax, ay, az = self:corner(x, y, level, high)
        local bx, by, bz = self:corner(x + 1, y, level, high)
        local cx, cy, cz = self:corner(x + 1, y + 1, level, high)
        local dx, dy, dz = self:corner(x, y + 1, level, high)
        quad(b, ax, ay, az, bx, by, bz, cx, cy, cz, dx, dy, dz, WHITE, 1, 1, self:uv(base))
    else
        self:piece(b, x, y, level, 0, 0, 1, 1, type(base) == "string" and rgb(base) or WHITE, 0, 1 + level * 0.07)
    end
    if value == "road" then
        local color = base == "water" and DECK or ASPHALT
        local n, s, w, e = self:isRoad(x, y - 1), self:isRoad(x, y + 1), self:isRoad(x - 1, y), self:isRoad(x + 1, y)
        self:piece(b, x, y, level, 0.16, 0.16, 0.84, 0.84, color, 0.001)
        if n then self:piece(b, x, y, level, 0.16, 0, 0.84, 0.16, color, 0.001) end
        if s then self:piece(b, x, y, level, 0.16, 0.84, 0.84, 1, color, 0.001) end
        if w then self:piece(b, x, y, level, 0, 0.16, 0.16, 0.84, color, 0.001) end
        if e then self:piece(b, x, y, level, 0.84, 0.16, 1, 0.84, color, 0.001) end
        -- a dash down the middle of straight road and into every bend
        if n then self:piece(b, x, y, level, 0.47, 0.08, 0.53, 0.38, PAINT, 0.0016) end
        if s then self:piece(b, x, y, level, 0.47, 0.62, 0.53, 0.92, PAINT, 0.0016) end
        if w then self:piece(b, x, y, level, 0.08, 0.47, 0.38, 0.53, PAINT, 0.0016) end
        if e then self:piece(b, x, y, level, 0.62, 0.47, 0.92, 0.53, PAINT, 0.0016) end
    end
    if level > 0 then
        local iso = self.mode == "iso"
        local south, east = self:level(x, y + 1), self:level(x + 1, y)
        if south < level then self:face(b, x, y + 1, x + 1, y + 1, level, south, iso and 0.65 or 0.85) end
        if iso then
            if east < level then self:face(b, x + 1, y + 1, x + 1, y, level, east, 0.9) end
        else
            if east < level then self:piece(b, x, y, level, 0.92, 0, 1, 1, DARK, 0.002) end
            if self:level(x - 1, y) < level then self:piece(b, x, y, level, 0, 0, 0.08, 1, DARK, 0.002) end
        end
        if self:level(x, y - 1) < level then self:piece(b, x, y, level, 0, 0, 1, 0.07, LIGHT, 0.002) end
    end
end

function W2:buildChunk(index)
    local cx, cy = index % self.across, index // self.across
    local x0, y0 = cx * CHUNK, cy * CHUNK
    local x1, y1 = math.min(x0 + CHUNK, self.width), math.min(y0 + CHUNK, self.height)
    local b = batch()
    for y = y0, y1 - 1 do
        for x = x0, x1 - 1 do self:drawCell(b, x, y) end
    end
    local mx, my = self:project((x0 + x1) * 0.5, (y0 + y1) * 0.5)
    local radius = 0
    for _, corner in ipairs({ { x0, y0 }, { x1, y0 }, { x1, y1 }, { x0, y1 } }) do
        local px, py = self:project(corner[1], corner[2])
        radius = math.max(radius, math.sqrt((px - mx) ^ 2 + (py - my) ^ 2))
    end
    local m = mesh(b)
    m.center, m.radius = { mx, my, 0 }, radius + self.top * STEP * self.tile
    kb.glTile(self.layer, "c" .. cx .. "_" .. cy, m)
end

-- the chunk nearest to the camera goes first

-- the chunks the screen can show, with a margin in tiles: first and last column and row
function W2:chunkRange(margin)
    local x0, y0, x1, y1 = math.huge, math.huge, -math.huge, -math.huge
    for c = 0, 3 do
        local tx, ty = self:unproject(((c % 2) - 0.5) * self.vw / self.zoom + self.camx, ((c // 2) - 0.5) * self.vh / self.zoom + self.camy)
        x0, y0, x1, y1 = math.min(x0, tx), math.min(y0, ty), math.max(x1, tx), math.max(y1, ty)
    end
    local down = (self.height + CHUNK - 1) // CHUNK
    return math.max(0, math.floor(x0 - margin) // CHUNK), math.max(0, math.floor(y0 - margin) // CHUNK),
        math.min(self.across - 1, math.floor(x1 + margin) // CHUNK), math.min(down - 1, math.floor(y1 + margin) // CHUNK)
end

-- builds what is missing or changed near the screen, nearest first; when too much is held, the farthest off screen goes
function W2:stream(set, dirty, want, margin, build, drop)
    local a0, b0, a1, b1 = self:chunkRange(margin)
    local tx, ty = self:unproject(self.camx, self.camy)
    local function far(i)
        local dx = (i % self.across + 0.5) * CHUNK - tx
        local dy = (i // self.across + 0.5) * CHUNK - ty
        return dx * dx + dy * dy
    end
    local t0 = kb.clock()
    repeat
        local best, bestd
        for cy = b0, b1 do
            for cx = a0, a1 do
                local i = cy * self.across + cx
                if (not want or want[i]) and (dirty[i] or not set.at[i]) then
                    local d = far(i)
                    if not bestd or d < bestd then best, bestd = i, d end
                end
            end
        end
        if not best then return end
        if not set.at[best] then
            if set.n >= KEEP then
                local old, oldd
                for i in pairs(set.at) do
                    local cx, cy = i % self.across, i // self.across
                    if cx < a0 or cx > a1 or cy < b0 or cy > b1 then
                        local d = far(i)
                        if not oldd or d > oldd then old, oldd = i, d end
                    end
                end
                if not old then return end
                set.at[old], set.n = nil, set.n - 1
                drop(self, old)
            end
            set.at[best], set.n = true, set.n + 1
        end
        dirty[best] = nil
        build(self, best)
    until kb.clock() - t0 >= 2
end

function W2:dropChunk(index)
    kb.glTile(self.layer, "c" .. (index % self.across) .. "_" .. (index // self.across), nil)
end

function W2:dropTall(index)
    kb.glTile(self.layer, "b" .. index, nil)
    kb.glTile(self.layer, "bs" .. index, nil)
end

-- units: a unit looks like a table. The app walks and draws it, so what the app needs goes there in one call per update.
local UNIT, REMOVE, SET, COLOR, PATH, FOLLOW, FIELD, ANIM = 2, 3, 4, 5, 6, 7, 8, 9
local LOOK, PROP, PROP_GONE, SHEET = 10, 11, 12, 13
local LOOKS = { angle = true, tint = true, alpha = true, sheet = true, turn = true, dirs = true, lift = true, bar = true }
local NUMBER = { x = 1, y = 2, speed = 3, size = 4, sprite = 6, idle = 7, walk = 8, selected = 9 }
local LIVE = { x = 1, y = 2, moving = 3, left = 4 }   -- changed by the app, read back when asked for

function W2:push(...)
    local out, n = self.out, self.outn
    for i = 1, select("#", ...) do out[n + i] = (select(i, ...)) end
    self.outn = n + select("#", ...)
end

function W2:flush()
    if self.outn == 0 then return end
    local out = self.out
    self.out, self.outn = {}, 0
    kb.world2dSync(self.layer, out)
end

function W2:animId(name)
    if not name then return 0 end
    local id = self.animIds[name]
    if not id then
        self.animCount = self.animCount + 1
        id = self.animCount
        self.animIds[name] = id
    end
    return id
end

function W2:fetch()
    if self.posStamp ~= self.stamp then
        self:flush()
        self.pos, self.posStamp = kb.world2dPositions(self.layer), self.stamp
    end
end

local function tintOf(value)
    if type(value) == "string" then return rgb(value) end
    return WHITE
end

local function pushLook(w, s, d)
    local angle, c = tonumber(d.angle), tintOf(d.tint)
    w:push(LOOK, s, angle or 0, angle and 1 or 0, c[1], c[2], c[3], tonumber(d.alpha) or 1,
        math.floor(tonumber(d.sheet) or 1), d.dirs or (d.turn and 1 or 0), tonumber(d.lift) or 0, tonumber(d.bar) or -1)
end

local UnitMT = {
    __index = function(u, key)
        local live = LIVE[key]
        if live then
            local w = rawget(u, "_w")
            w:fetch()
            local v = w.pos[rawget(u, "_s") * 4 + live]
            if live > 2 then return v == 1 end
            return v
        end
        return rawget(u, "_d")[key]
    end,
    __newindex = function(u, key, value)
        local w, s, d = rawget(u, "_w"), rawget(u, "_s"), rawget(u, "_d")
        if LOOKS[key] then
            d[key] = value
            pushLook(w, s, d)
        elseif key == "x" or key == "y" then
            w:push(SET, s, NUMBER[key], value)
            w.pos[s * 4 + LIVE[key]] = value
        elseif NUMBER[key] then
            d[key] = value
            local v = value
            if key == "selected" then v = value and 1 or 0
            elseif key == "idle" or key == "walk" then v = w:animId(value) end
            w:push(SET, s, NUMBER[key], v or 0)
        elseif key == "color" then
            d.color = value
            local c = rgb(value or "#E53935")
            w:push(COLOR, s, c[1], c[2], c[3])
        elseif key == "path" then
            d.path = value
            local n = value and math.max(0, #value - 1) or 0
            w:push(PATH, s, n)
            local out, at = w.out, w.outn   -- written straight in: one call per step was slow with many units
            for i = 2, n + 1 do
                local step = value[i]
                out[at + 1], out[at + 2] = step.x, step.z
                at = at + 2
            end
            w.outn = at
        elseif key == "field" then
            d.field = value
            w:push(FOLLOW, s, value and value.id or 0)
        elseif key ~= "moving" and key ~= "left" then
            rawset(u, key, value)
        end
    end,
}

function W2:unit(o)
    o = o or {}
    local d = { speed = o.speed or 3, size = o.size or 0.8, color = o.color or "#E53935",
        sprite = o.sprite, idle = o.idle, walk = o.walk, selected = false,
        angle = o.angle, tint = o.tint, alpha = o.alpha, sheet = o.sheet, turn = o.turn, dirs = o.dirs, lift = o.lift, bar = o.bar }
    local s = table.remove(self.freeSlots)
    if not s then s = self.slotCount; self.slotCount = s + 1 end
    local u = setmetatable({ _w = self, _s = s, _d = d, team = o.team, data = o.data }, UnitMT)
    local x, y, c = o.x or 0.5, o.y or 0.5, rgb(d.color)
    self:push(UNIT, s, x, y, d.speed, d.size, c[1], c[2], c[3], d.sprite or 0, self:animId(d.idle), self:animId(d.walk), 0)
    if d.angle or d.tint or d.alpha or d.sheet or d.turn or d.dirs or d.lift or d.bar then pushLook(self, s, d) end
    local pos, a = self.pos, s * 4
    pos[a + 1], pos[a + 2], pos[a + 3], pos[a + 4] = x, y, 0, 0
    self.slots[s] = u
    self.units[#self.units + 1] = u
    d.sight = o.sight
    if self.fogOn then self:pushSight(u) end
    self.dirty, self.hashStamp = true, nil
    return u
end

function W2:remove(unit)
    for i = #self.units, 1, -1 do
        if self.units[i] == unit then
            local x, y = unit.x, unit.y
            local s, d = rawget(unit, "_s"), rawget(unit, "_d")
            for j = #self.props, 1, -1 do
                local p = self.props[j]
                if p and rawget(p, "_d").parent == unit then self:removeSprite(p) end
            end
            self:push(REMOVE, s)
            self.slots[s] = nil
            self.freeSlots[#self.freeSlots + 1] = s
            table.remove(self.units, i)
            -- what the script still holds is a plain table with the last values
            setmetatable(unit, nil)
            for k, v in pairs(d) do unit[k] = v end
            unit._w, unit._s, unit._d, unit.x, unit.y, unit.moving, unit.dead = nil, nil, nil, x, y, false, true
            self.dirty = true
            return true
        end
    end
    return false
end

-- free sprites: pictures that do not walk or block, alone or on top of a unit
local PROP_KEYS = { x = true, y = true, sprite = true, sheet = true, size = true, w = true, h = true, angle = true,
    tint = true, color = true, alpha = true, flip = true, soft = true, top = true, parent = true,
    lift = true, shape = true, glow = true, shadow = true, glyph = true }

local PropMT = {
    __index = function(p, key)
        local d = rawget(p, "_d")
        return d and d[key]
    end,
    __newindex = function(p, key, value)
        if PROP_KEYS[key] then
            rawget(p, "_d")[key] = value
            rawget(p, "_w"):pushSprite(p)
        else
            rawset(p, key, value)
        end
    end,
}

function W2:pushSprite(p)
    local d, parent = rawget(p, "_d"), rawget(p, "_d").parent
    local slot, under, alpha = rawget(p, "_s"), -1, tonumber(d.alpha) or 1
    if parent then
        under = rawget(parent, "_s")
        if not under then under, alpha = -1, 0 end   -- the unit is gone
    end
    local size = tonumber(d.size) or 1
    local picture = math.floor(tonumber(d.sprite) or 0)
    local c
    if picture > 0 then c = tintOf(d.tint) else c = tintOf(d.color) end
    local flags = (d.flip and 1 or 0) + (d.soft and 2 or 0) + (d.top and 4 or 0) + (d.shape == "rect" and 8 or 0)
        + ((d.glow or d.shape == "glow") and 16 or 0) + (d.shadow and 64 or 0)
    local sheet = math.floor(tonumber(d.sheet) or 1)
    if d.glyph then picture, sheet, flags = d.glyph[1], d.glyph[2], flags + 32 end
    local at = parent and 0 or 0.5
    self:push(PROP, slot, under, tonumber(d.x) or at, tonumber(d.y) or at, tonumber(d.w) or size, tonumber(d.h) or size,
        tonumber(d.angle) or 0, c[1], c[2], c[3], alpha, picture, sheet, flags, tonumber(d.lift) or 0)
    if self.outn > 20000 then self:flush() end
end

function W2:sprite(o)
    o = o or {}
    local d = {}
    for key in pairs(PROP_KEYS) do d[key] = o[key] end
    local s = table.remove(self.freeProps)
    if not s then s = self.propCount; self.propCount = s + 1 end
    local p = setmetatable({ _w = self, _s = s, _d = d, _i = #self.props + 1, data = o.data }, PropMT)
    self.props[#self.props + 1] = p
    self:pushSprite(p)
    self.dirty = true
    if o.life then self:fade({ p }, o.life, o.rise) end
    return p
end

-- effects with a life: they fade out in the second half, can rise, and remove themselves
function W2:fade(parts, life, rise)
    local alpha = {}
    for i, p in ipairs(parts) do alpha[i] = p.alpha or 1 end
    self.timed[#self.timed + 1] = { parts = parts, alpha = alpha, age = 0, life = life, rise = rise }
end

local function group(world, parts)
    return { parts = parts, remove = function()
        for _, p in ipairs(parts) do world:removeSprite(p) end
    end }
end

-- line(x1, y1, x2, y2, { color, width = 0.08, lift, glow, alpha, life })
function W2:line(x1, y1, x2, y2, o)
    o = o or {}
    local ax, ay = self:project(x1, y1)
    local bx, by = self:project(x2, y2)
    local width = o.width or 0.08
    local length = math.sqrt((bx - ax) ^ 2 + (by - ay) ^ 2) / self.tile
    return self:sprite({ x = (x1 + x2) * 0.5, y = (y1 + y2) * 0.5, w = length + width * 0.5, h = width,
        angle = math.deg(math.atan(by - ay, bx - ax)), shape = "rect", color = o.color or "#FFFFFF", lift = o.lift,
        glow = o.glow, alpha = o.alpha, top = o.top ~= false, life = o.life })
end

-- outline(x, y, w, h, style): the edges of a tile area (a diamond in iso)
function W2:outline(x, y, w, h, o)
    o = o or {}
    local s = {}
    for k, v in pairs(o) do s[k] = v end
    s.life = nil
    local parts = { self:line(x, y, x + w, y, s), self:line(x + w, y, x + w, y + h, s),
        self:line(x + w, y + h, x, y + h, s), self:line(x, y + h, x, y, s) }
    if o.life then self:fade(parts, o.life) end
    return group(self, parts)
end

-- text(x, y, "HP 100", { size = 0.5 (letter height in tiles), color, parent = unit, lift, life, rise, alpha })
-- with a parent, x and y are the offset from the unit. Small letters are drawn as capitals.
function W2:text(x, y, value, o)
    o = o or {}
    value = tostring(value):upper():sub(1, 48)
    local size, t = o.size or 0.45, self.tile
    local step = size * t * 6 / 7
    local parts = {}
    local function letter(glyph, sx, sy, color)
        local dx, dy = self:unproject(sx, sy)
        parts[#parts + 1] = self:sprite({ parent = o.parent, x = (x or 0) + dx, y = (y or 0) + dy, w = size * 5 / 7, h = size,
            glyph = glyph, color = color, lift = o.lift, alpha = o.alpha, top = true })
    end
    for i = 1, #value do
        local glyph = FONT[value:sub(i, i)]
        if glyph then
            local sx = (i - (#value + 1) * 0.5) * step
            letter(glyph, sx + size * t / 7, size * t / 7, "#101014")   -- drop shadow
            letter(glyph, sx, 0, o.color or "#FFFFFF")
        end
    end
    if o.life then self:fade(parts, o.life, o.rise) end
    return group(self, parts)
end

function W2:effects(dt)
    local timed = self.timed
    for i = #timed, 1, -1 do
        local e = timed[i]
        e.age = e.age + dt
        local k = e.age / e.life
        if e.light then
            e.light.strength = e.strength * math.max(0, 1 - k)
            self.relight = true
            if k >= 1 then self:removeLight(e.light) end
        else
            for j, p in ipairs(e.parts) do
                if not p.dead then
                    if k >= 1 then self:removeSprite(p)
                    else
                        if e.rise then p.lift = (p.lift or 0) + e.rise * dt end
                        if k > 0.5 then p.alpha = e.alpha[j] * (1 - k) * 2 end
                    end
                end
            end
        end
        if k >= 1 then table.remove(timed, i) end
    end
end

function W2:removeSprite(p)
    local i = rawget(p, "_i")
    if not i or self.props[i] ~= p then return false end
    local s, d = rawget(p, "_s"), rawget(p, "_d")
    self:push(PROP_GONE, s)
    self.freeProps[#self.freeProps + 1] = s
    local last = table.remove(self.props)
    if last ~= p then
        self.props[i] = last
        rawset(last, "_i", i)
    end
    setmetatable(p, nil)
    for k, v in pairs(d) do p[k] = v end
    p._w, p._s, p._d, p._i, p.dead = nil, nil, nil, nil, true
    self.dirty = true
    return true
end

function W2:anim(name, def)
    self.anims[name] = def
    local frames = def.frames or {}
    self:push(ANIM, self:animId(name), def.fps or 8, def.loop == false and 0 or 1, #frames)
    for _, f in ipairs(frames) do self:push(f) end
end

function W2:selected()
    local out = {}
    for _, u in ipairs(self.units) do if u.selected then out[#out + 1] = u end end
    return out
end

function W2:clearSelection()
    for _, u in ipairs(self.units) do if u.selected then u.selected = false end end
    self.dirty = true
end

function W2:selectAll()
    local n = 0
    for _, u in ipairs(self.units) do
        u.selected = self.team == nil or u.team == self.team
        if u.selected then n = n + 1 end
    end
    self.dirty = true
    return n
end

function W2:selectRect(x1, y1, x2, y2)
    if x1 > x2 then x1, x2 = x2, x1 end
    if y1 > y2 then y1, y2 = y2, y1 end
    local n = 0
    for _, u in ipairs(self.units) do
        local sx, sy = self:toScreen(u.x, u.y)
        u.selected = sx >= x1 and sx <= x2 and sy >= y1 and sy <= y2 and (self.team == nil or u.team == self.team)
        if u.selected then n = n + 1 end
    end
    self.dirty = true
    return n
end

-- sends the units to free cells around the target, so a group does not pile up on one spot
function W2:order(tx, ty, units)
    units = units or self:selected()
    local live, slots, n = {}, {}, 0
    for i = 1, #units do
        local u = units[i]
        local s = rawget(u, "_s")   -- a removed unit has none
        if s then n = n + 1; live[n], slots[n] = u, s end
    end
    if n == 0 then return 0 end
    self:flush()
    self.fieldCount = self.fieldCount + 1
    -- the app picks the cells and builds the flow field (12.3.0 beta 11)
    local r = kb.world2dOrder(self.layer, tx, ty, self.flowFrom or 0, self.fieldCount, slots)
    local count = math.floor(r[1])
    local field
    if r[2] == 1 then field = { id = self.fieldCount } end
    for i = 1, count do
        local u = live[i]
        rawget(u, "_d").field = field
        rawset(u, "goal", nil)
        if not field then self:ask(u, { r[2 * i + 1], r[2 * i + 2] }) end
    end
    self.dirty = true
    return count
end

function W2:ask(u, spot)
    rawset(u, "goal", spot)
    self.queueEnd = self.queueEnd + 1
    self.queue[self.queueEnd] = u
end

-- paths are searched a few at a time (about 5 ms per update), so a big order does not freeze a tick
function W2:paths()
    local t0 = kb.clock()
    self:flush()   -- new units are known to the app before their position is read
    while self.queueStart <= self.queueEnd do
        local u = self.queue[self.queueStart]
        self.queue[self.queueStart] = nil
        self.queueStart = self.queueStart + 1
        if u.goal and not u.dead then
            local at = kb.world2dPositions(self.layer, rawget(u, "_s"))   -- one unit only, not all of them
            local goal = u.goal
            local path = self.grid:find(at[1], at[2], goal[1], goal[2], { radius = 3, maxNodes = clamp(self.width * self.height, 20000, 400000) })
            u.path = path
            rawset(u, "step", 2)
            rawset(u, "goal", nil)
            local d = rawget(u, "_d")
            if d.field then
                -- a path with steps already ends the field in the app
                if path and #path > 1 then d.field = nil else u.field = nil end
            end
            self.dirty = true
            if kb.clock() - t0 >= 2 then break end
        end
    end
end

-- walking, animation and the unit sprites, all in the app
function W2:step(dt)
    self:flush()
    local p = { dt, self.dirty and 1 or 0, self.camx, self.camy, self.zoom, self.vw, self.vh, self.tile,
        self.mode == "iso" and 1 or 0, self.cols, self.rows, self.atlas and 1 or 0 }
    local box = self.box
    if box then p[13], p[14], p[15], p[16] = box[1], box[2], box[3], box[4]
    else p[13], p[14], p[15], p[16] = 0, 0, 0, 0 end
    p[17], p[18], p[19], p[20] = self.relief and 1 or 0, self.sun.x, self.sun.y, box and 1 or 0
    self.dirty = false
    local r = kb.world2dStep(self.layer, p)
    self.stamp = self.stamp + 1
    local i = 1
    for _ = 1, r[i] do
        local u = self.slots[r[i + 1]]
        if u then self:ask(u, { r[i + 2], r[i + 3] }) end
        i = i + 3
    end
    i = i + 1
    for _ = 1, r[i] do
        i = i + 1
        local u = self.slots[r[i]]
        if u then rawget(u, "_d").path = nil end   -- the app has dropped it already
    end
end

local NONE = {}

function W2:separate()
    local w, cells = self.width, {}
    for _, u in ipairs(self.units) do
        local key = math.floor(u.y) * w + math.floor(u.x)
        local list = cells[key]
        if list then list[#list + 1] = u else cells[key] = { u } end
    end
    self.phase = self.phase % 4 + 1
    for i = self.phase, #self.units, 4 do
        local a = self.units[i]
        local cx, cy = math.floor(a.x), math.floor(a.y)
        for oy = -1, 1 do
            for ox = -1, 1 do
                for _, b in ipairs(cells[(cy + oy) * w + cx + ox] or NONE) do
                    if a ~= b then
                        local dx, dy = a.x - b.x, a.y - b.y
                        local d, want = math.sqrt(dx * dx + dy * dy), (a.size + b.size) * 0.35
                        if d < want then
                            if d < 0.001 then dx, dy, d = math.cos(i), math.sin(i), 1 end
                            local push = (want - d) * 0.5
                            local nx, ny = a.x + dx / d * push, a.y + dy / d * push
                            if not self:blocked(math.floor(nx), math.floor(ny)) then
                                a.x, a.y, self.dirty = nx, ny, true
                            end
                        end
                    end
                end
            end
        end
    end
end

-- buildings (for city games): a box on the map that blocks its cells
function W2:canPlace(x, y, w, h)
    for cy = y, y + h - 1 do
        for cx = x, x + w - 1 do
            if self:blocked(cx, cy) or self:isRoad(cx, cy) or self:level(cx, cy) ~= self:level(x, y) then return false end
        end
    end
    for _, u in ipairs(self.units) do
        if u.x >= x and u.x < x + w and u.y >= y and u.y < y + h then return false end
    end
    return true
end

function W2:building(o)
    local x, y, w, h = math.floor(o.x), math.floor(o.y), o.w or 2, o.h or 2
    if not self:canPlace(x, y, w, h) then return nil end
    for cy = y, y + h - 1 do
        for cx = x, x + w - 1 do self:block(cx, cy, true) end
    end
    local b = { x = x, y = y, w = w, h = h, color = o.color or "#B0855A", tall = o.tall or self.tile, sprite = o.sprite, sheet = o.sheet, data = o.data, team = o.team, sight = o.sight }
    self.buildings[#self.buildings + 1] = b
    self.miniStale = true
    if self.fogOn then self:pushSources() end
    b.chunk = (y // CHUNK) * self.across + x // CHUNK
    local cell = self.cells[b.chunk] or {}
    self.cells[b.chunk] = cell
    cell[#cell + 1] = b
    self.dirtyBuildings[b.chunk], self.cullDirty = true, true
    return b
end

function W2:removeBuilding(building)
    for i, b in ipairs(self.buildings) do
        if b == building then
            for cy = b.y, b.y + b.h - 1 do
                for cx = b.x, b.x + b.w - 1 do self:block(cx, cy, false) end
            end
            table.remove(self.buildings, i)
            local cell = self.cells[b.chunk]
            for j = #cell, 1, -1 do
                if cell[j] == b then table.remove(cell, j) end
            end
            self.dirtyBuildings[b.chunk], self.cullDirty = true, true
            self.miniStale = true
            if self.fogOn then self:pushSources() end
            return true
        end
    end
    return false
end

function W2:drawBuilding(out, b)
    local x0, y0, x1, y1 = b.x, b.y, b.x + b.w, b.y + b.h
    local color, tall = rgb(b.color), b.tall
    local ax, ay = self:project(x0, y0)
    local bx, by = self:project(x1, y0)
    local cx, cy = self:project(x1, y1)
    local dx, dy = self:project(x0, y1)
    local raise = self:level(x0, y0) * STEP * self.tile
    ay, by, cy, dy = ay - raise, by - raise, cy - raise, dy - raise
    -- on raised ground the flat kinds of building come a little nearer, so the ground under them does not cover them
    local row = b.y + b.h * 0.5
    if raise > 0 then row = math.max(row, y1 - 0.75) end
    if self:pictured(b) then
        local z, sheet = self:depth(b.x + b.w * 0.5, row), b.sheet or 1
        local kind = 1 + (sheet - 1) * 0.1
        if self.mode == "iso" then rect(out, dx, cy - (bx - dx), bx, cy, z, WHITE, kind, self:uv(b.sprite, sheet))
        else rect(out, ax, ay, cx, cy, z, WHITE, kind, self:uv(b.sprite, sheet)) end
    elseif self.mode == "iso" then
        local za, zb, zc, zd = self:depth(x0, y0), self:depth(x1, y0), self:depth(x1, y1), self:depth(x0, y1)
        quad(out, dx, dy - tall, zd, cx, cy - tall, zc, cx, cy, zc, dx, dy, zd, color, 0.6, 0)
        quad(out, cx, cy - tall, zc, bx, by - tall, zb, bx, by, zb, cx, cy, zc, color, 0.8, 0)
        quad(out, ax, ay - tall, za, bx, by - tall, zb, cx, cy - tall, zc, dx, dy - tall, zd, color, 1.1, 0)
    elseif self.relief then
        -- top view with relief: a front wall with windows and a raised roof
        local z, h, t = self:depth(b.x + b.w * 0.5, row), b.tall * 0.6, self.tile
        local edge = t * 0.12
        quad(out, dx, cy - h, z, cx, cy - h, z, cx, cy, z, dx, cy, z, color, 0.52, 0)
        if h >= t * 0.3 then
            for i = 0, b.w * 2 - 1 do
                local wx = ax + i * t * 0.5 + t * 0.13
                rect(out, wx, cy - h * 0.72, wx + t * 0.24, cy - h * 0.28, z - 0.001, rgb("#22304A"), -1)
            end
        end
        quad(out, ax, ay - h, z - 0.002, bx, by - h, z - 0.002, cx, cy - h, z - 0.002, dx, dy - h, z - 0.002, color, 1.05, 0)
        quad(out, ax + edge, ay - h + edge, z - 0.003, bx - edge, by - h + edge, z - 0.003,
            cx - edge, cy - h - edge, z - 0.003, dx + edge, dy - h - edge, z - 0.003, color, 0.86, 0)
    else
        local z, edge = self:depth(b.x + b.w * 0.5, row), self.tile * 0.15
        quad(out, ax, ay, z, bx, by, z, cx, cy, z, dx, dy, z, color, 0.65, 0)
        rect(out, ax + edge, ay + edge, cx - edge, cy - edge, z - 0.001, color, 0)
    end
end

local BLACK = { 0, 0, 0 }

-- the shadow of a box is the outline around its footprint and the footprint moved away from the sun
function W2:drawShadowChunk(index)
    local out, name = batch(), "bs" .. index
    for _, b in ipairs(self.cells[index] or {}) do
        local reach = b.tall * 0.8
        local points = {}
        local level = self:level(b.x, b.y)
        local z = level > 0 and self:depth(b.x + b.w * 0.5, b.y + b.h) + self:bias() - 0.001 or 0.94
        for c = 0, 3 do
            local px, py = self:project(b.x + (c % 2) * b.w, b.y + (c // 2) * b.h)
            py = py - level * STEP * self.tile
            points[#points + 1] = { px, py }
            points[#points + 1] = { px + self.sun.x * reach, py + self.sun.y * reach }
        end
        table.sort(points, function(a, c) return a[1] < c[1] or (a[1] == c[1] and a[2] < c[2]) end)
        local function turn(o, a, c) return (a[1] - o[1]) * (c[2] - o[2]) - (a[2] - o[2]) * (c[1] - o[1]) end
        local hull = {}
        local function add(point, floor)
            while #hull > floor and turn(hull[#hull - 1], hull[#hull], point) <= 0 do hull[#hull] = nil end
            hull[#hull + 1] = point
        end
        for i = 1, #points do add(points[i], 1) end
        local lower = #hull
        for i = #points - 1, 1, -1 do add(points[i], lower) end
        hull[#hull] = nil
        local a = hull[1]
        for i = 2, #hull - 1 do
            local p, q = hull[i], hull[i + 1]
            quad(out, a[1], a[2], z, p[1], p[2], z, q[1], q[2], z, q[1], q[2], z, BLACK, 1, -2, 0, 1, 1, 0, 0.35)
        end
    end
    if out.n == 0 then kb.glTile(self.layer, name, nil) return end
    local m = mesh(out)
    m.soft = true
    kb.glTile(self.layer, name, m)
end

-- one mesh per map chunk, with bounds, so chunks off the screen are not drawn
function W2:drawBuildingChunk(index)
    if self.relief then self:drawShadowChunk(index) end
    local out, x1, y1, x2, y2 = batch(), math.huge, math.huge, -math.huge, -math.huge
    for _, b in ipairs(self.cells[index] or {}) do
        if not b.hidden then
            self:drawBuilding(out, b)
            for c = 0, 3 do
                local px, py = self:project(b.x + (c % 2) * b.w, b.y + (c // 2) * b.h)
                local raise = self:level(b.x, b.y) * STEP * self.tile
                x1, y1, x2, y2 = math.min(x1, px), math.min(y1, py - b.tall - raise), math.max(x2, px), math.max(y2, py)
            end
        end
    end
    local name = "b" .. index
    if out.n == 0 then kb.glTile(self.layer, name, nil) return end
    local m = mesh(out)
    m.center, m.radius = { (x1 + x2) * 0.5, (y1 + y2) * 0.5, 0 }, math.sqrt((x2 - x1) ^ 2 + (y2 - y1) ^ 2) * 0.5
    kb.glTile(self.layer, name, m)
end

function W2:hide(b, hidden)
    if (b.hidden or false) == hidden then return end
    b.hidden = hidden
    self.hidden = self.hidden + (hidden and 1 or -1)
    self.dirtyBuildings[b.chunk] = true
end

-- Which buildings are completely behind taller ones (iso only; the view angle never changes, so this holds until buildings change).
-- u = tx - ty is a screen column, s = tx + ty the screen height. Footprints have whole corners, so three samples per column strip are enough.
-- In one column a building is hidden when a single building in front of it reaches at least as high.
function W2:occlude()
    local t0 = kb.clock()
    local columns, owner, near, top, n = {}, {}, {}, {}, 0
    for _, b in ipairs(self.buildings) do
        if not self:pictured(b) then
            local x2, y2, h = b.x + b.w, b.y + b.h, b.tall * 2 / self.tile
            for k = b.x - y2, x2 - b.y - 1 do
                for i = 1, 3 do
                    local u = k + (i == 1 and 0.001 or i == 2 and 0.5 or 0.999)
                    local col = columns[k * 3 + i]
                    if not col then col = {}; columns[k * 3 + i] = col end
                    n = n + 1
                    owner[n], near[n] = b, math.max(2 * b.x - u, 2 * b.y + u)
                    top[n] = near[n] - h
                    col[#col + 1] = n
                end
            end
        end
        kb.pause()
    end
    local seen = {}
    local function front(a, c) return near[a] > near[c] end
    for _, col in pairs(columns) do
        table.sort(col, front)
        local high = math.huge
        for _, e in ipairs(col) do
            if high > top[e] + 0.000001 then seen[owner[e]] = true end
            if top[e] < high then high = top[e] end
        end
        kb.pause()
    end
    for _, b in ipairs(self.buildings) do
        self:hide(b, not seen[b] and not self:pictured(b))
    end
    kb.log(string.format("world2d: %d of %d buildings are hidden (%.0f ms)", self.hidden, #self.buildings, kb.clock() - t0))
end

function W2:cull()
    self.cullDirty = false
    if self.cullJob then self.cullJob.cancel(); self.cullJob = nil end
    if self.mode == "iso" and self.occlusion and self.top == 0 then
        self.cullJob = kb.slice(function() self:occlude() end, { budget = 6, every = 10 })
    else
        for _, b in ipairs(self.buildings) do self:hide(b, false) end
    end
end

function W2:stats()
    return { units = #self.units, buildings = #self.buildings, hidden = self.hidden, sprites = #self.props }
end

-- gestures: tap, one finger drag = pan, hold then drag = selection box, two fingers = zoom
function W2:tap(sx, sy)
    local best, bestd
    for _, u in ipairs(self.units) do
        if self.team == nil or u.team == self.team then
            local ux, uy = self:toScreen(u.x, u.y)
            if self.mode == "iso" then uy = uy - u.size * self.tile * self.zoom * 0.5 end
            uy = uy - (u.lift or 0) * self.tile * self.zoom
            local d = (ux - sx) ^ 2 + (uy - sy) ^ 2
            local reach = math.max(16, u.size * self.tile * self.zoom * 0.6)
            if d <= reach * reach and (not bestd or d < bestd) then best, bestd = u, d end
        end
    end
    if best then
        self:clearSelection()
        best.selected = true
        return "select", 1
    end
    local tx, ty = self:toTile(sx, sy)
    if #self:selected() > 0 then
        self:order(tx, ty)
        return "order", tx, ty
    end
    return "tap", tx, ty
end

function W2:twoFingers()
    local a, b
    for _, f in pairs(self.fingers) do
        if not a then a = f elseif not b then b = f end
    end
    return a, b
end

-- feed it every "touch" event; returns "select", count / "order", x, y / "tap", x, y / nil
function W2:touch(e)
    local id = e.pointer
    if e.type == "cancel" then
        self.fingers, self.count, self.gesture, self.box, self.dirty = {}, 0, nil, nil, true
    elseif e.type == "down" then
        if not self.fingers[id] then self.count = self.count + 1 end
        self.fingers[id] = { x = e.x, y = e.y, sx = e.x, sy = e.y, t = kb.clock() }
        if self.count == 1 then self.gesture = self:miniTap(e.x, e.y) and "mini" or "tap"
        else self.gesture, self.box, self.dirty = "pinch", nil, true end
    elseif e.type == "move" then
        local f = self.fingers[id]
        if not f then return end
        if self.gesture == "pinch" then
            local a, b = self:twoFingers()
            if not b then return end
            local od = math.sqrt((a.x - b.x) ^ 2 + (a.y - b.y) ^ 2)
            local ox, oy = (a.x + b.x) * 0.5, (a.y + b.y) * 0.5
            f.x, f.y = e.x, e.y
            local nd = math.sqrt((a.x - b.x) ^ 2 + (a.y - b.y) ^ 2)
            local nx, ny = (a.x + b.x) * 0.5, (a.y + b.y) * 0.5
            local wx = (ox - self.vw * 0.5) / self.zoom + self.camx
            local wy = (oy - self.vh * 0.5) / self.zoom + self.camy
            local zoom = clamp(self.zoom * (od > 1 and nd / od or 1), self.minZoom, self.maxZoom)
            self:camera(wx - (nx - self.vw * 0.5) / zoom, wy - (ny - self.vh * 0.5) / zoom, zoom)
            return
        end
        if self.gesture == "tap" and (e.x - f.sx) ^ 2 + (e.y - f.sy) ^ 2 > 100 then
            self.gesture = kb.clock() - f.t >= 300 and "box" or "pan"
        end
        if self.gesture == "pan" then
            self:camera(self.camx - (e.x - f.x) / self.zoom, self.camy - (e.y - f.y) / self.zoom)
        elseif self.gesture == "box" then
            self.box, self.dirty = { f.sx, f.sy, e.x, e.y }, true
        end
        if self.gesture == "mini" then self:miniTap(e.x, e.y) end
        f.x, f.y = e.x, e.y
    elseif e.type == "up" then
        if not self.fingers[id] then return end
        self.fingers[id], self.count = nil, self.count - 1
        if self.count > 0 then
            self.gesture = "wait"
            return
        end
        local gesture, box = self.gesture, self.box
        self.gesture, self.box, self.dirty = nil, nil, true
        if gesture == "mini" then return "minimap" end
        if gesture == "box" and box and (math.abs(box[3] - box[1]) > 10 or math.abs(box[4] - box[2]) > 10) then
            return "select", self:selectRect(box[1], box[2], box[3], box[4])
        end
        if gesture == "tap" or gesture == "box" then return self:tap(e.x, e.y) end
    end
end

-- call from a timer; dt in seconds
-- 12.3.0 beta 15: physics. A body is a box (x, y = its centre, in tiles) that falls, stops at blocked cells and
-- reports triggers and touches. Gravity is in tiles per second per second, and +y is down the screen
function W2:gravity(x, y) self.gx, self.gy = x or 0, y or 0 end

function W2:body(o)
    o = o or {}
    local w, h = o.w or o.size or 0.8, o.h or o.size or 0.8
    local b = { x = o.x or 0.5, y = o.y or 0.5, w = w, h = h, vx = o.vx or 0, vy = o.vy or 0,
        gravity = o.gravity or 1, bounce = o.bounce or 0, onTouch = o.onTouch, data = o.data,
        onGround = false, hitWall = false, touching = {} }
    local shape = o.shape
    if not o.sprite then shape = shape or "rect" end
    b.look = self:sprite({ x = b.x, y = b.y, w = w, h = h, sprite = o.sprite, sheet = o.sheet, shape = shape, color = o.color or "#E5484D" })
    self.bodies[#self.bodies + 1] = b
    return b
end

function W2:removeBody(body)
    for i, b in ipairs(self.bodies) do
        if b == body then
            table.remove(self.bodies, i)
            body.dead = true
            self:removeSprite(body.look)
            for _, other in ipairs(self.bodies) do other.touching[body] = nil end
            for _, t in ipairs(self.triggers) do t.inside[body] = nil end
            return true
        end
    end
    return false
end

-- an area that reports bodies: x, y is its top left corner
function W2:trigger(o)
    local t = { x = o.x or 0, y = o.y or 0, w = o.w or 1, h = o.h or 1, onEnter = o.onEnter, onExit = o.onExit, data = o.data, inside = {} }
    self.triggers[#self.triggers + 1] = t
    return t
end

function W2:removeTrigger(trigger)
    for i, t in ipairs(self.triggers) do
        if t == trigger then
            table.remove(self.triggers, i)
            t.dead = true
            return true
        end
    end
    return false
end

-- the first blocked cell under a box, or nothing
function W2:hits(x, y, w, h)
    for cy = math.floor(y - h / 2 + 1e-6), math.floor(y + h / 2 - 1e-6) do
        for cx = math.floor(x - w / 2 + 1e-6), math.floor(x + w / 2 - 1e-6) do
            if self:blocked(cx, cy) then return cx, cy end
        end
    end
end

-- one small move along one axis; true if a cell stopped it
function W2:slide(b, dx, dy)
    local x, y = b.x + dx, b.y + dy
    local cx, cy = self:hits(x, y, b.w, b.h)
    if not cx then
        b.x, b.y = x, y
        return false
    end
    if dx > 0 then b.x = cx - b.w / 2
    elseif dx < 0 then b.x = cx + 1 + b.w / 2
    elseif dy > 0 then b.y = cy - b.h / 2
    else b.y = cy + 1 + b.h / 2 end
    return true
end

local function overlaps(a, x, y, w, h)
    return math.abs(a.x - x) * 2 < a.w + w and math.abs(a.y - y) * 2 < a.h + h
end

function W2:physics(dt)
    if dt <= 0 then return end
    dt = math.min(dt, 0.1)
    for _, b in ipairs(self.bodies) do
        b.vx = clamp(b.vx + self.gx * b.gravity * dt, -40, 40)
        b.vy = clamp(b.vy + self.gy * b.gravity * dt, -40, 40)
        b.onGround, b.hitWall = false, false
        if self:hits(b.x, b.y, b.w, b.h) then
            b.vx, b.vy = 0, 0   -- inside a block: it stays put
        else
            -- small steps, so a fast body cannot jump through a wall
            local n = math.max(1, math.ceil(math.max(math.abs(b.vx), math.abs(b.vy)) * dt / 0.4))
            local sx, sy = b.vx * dt / n, b.vy * dt / n
            for _ = 1, n do
                if sx ~= 0 and self:slide(b, sx, 0) then
                    b.hitWall = true
                    b.vx, sx = -b.vx * b.bounce, 0
                end
                if sy ~= 0 and self:slide(b, 0, sy) then
                    if sy * self.gy > 0 then b.onGround = true end
                    if math.abs(b.vy) > 1 then b.vy = -b.vy * b.bounce else b.vy = 0 end
                    sy = 0
                end
            end
        end
        local d = rawget(b.look, "_d")
        if d and (d.x ~= b.x or d.y ~= b.y) then
            d.x, d.y = b.x, b.y
            self:pushSprite(b.look)
        end
    end
    -- callbacks run after the loops, so a script may remove bodies and triggers in them
    local calls = {}
    for _, t in ipairs(self.triggers) do
        for _, b in ipairs(self.bodies) do
            local now = overlaps(b, t.x + t.w / 2, t.y + t.h / 2, t.w, t.h)
            if now ~= (t.inside[b] == true) then
                t.inside[b] = now or nil
                local fn
                if now then fn = t.onEnter else fn = t.onExit end
                if fn then calls[#calls + 1] = { fn, b, t } end
            end
        end
    end
    for _, a in ipairs(self.bodies) do
        if a.onTouch then
            for _, b in ipairs(self.bodies) do
                if a ~= b then
                    local now = overlaps(a, b.x, b.y, b.w, b.h)
                    if now and not a.touching[b] then calls[#calls + 1] = { a.onTouch, a, b } end
                    a.touching[b] = now or nil
                end
            end
        end
    end
    for _, c in ipairs(calls) do
        if not c[2].dead and not c[3].dead then c[1](c[2], c[3]) end
    end
end

function W2:update(dt)
    if self.gesture == "tap" then
        local f = self:twoFingers()
        if f and kb.clock() - f.t >= 300 then
            self.gesture, self.box, self.dirty = "box", { f.sx, f.sy, f.sx, f.sy }, true
        end
    end
    self:effects(dt)
    if self.wetCount > 0 then self.relight = true end   -- the waves move
    self:paths()
    self:stream(self.built, self.dirtyChunks, nil, 4 + self.top, W2.buildChunk, W2.dropChunk)
    if self.cullDirty then self:cull() end
    self:stream(self.builtTall, self.dirtyBuildings, self.cells, CHUNK, W2.drawBuildingChunk, W2.dropTall)
    if self.mini and self.miniStale and kb.clock() - self.miniAt >= 500 then self:pushMini() end
    if self.relight and not self.moved then
        self.relight = false
        kb.glUniforms(self.layer, self:uniforms())
    end
    if self.moved then
        self.moved, self.dirty, self.relight = false, true, false
        kb.glUniforms(self.layer, self:uniforms())
        kb.glTileView(self.layer, { self.camx, self.camy, 0 }, math.sqrt(self.vw ^ 2 + self.vh ^ 2) * 0.5 / self.zoom + self.tile)
    end
    if self.bodies[1] then self:physics(dt) end
    self:step(dt)
    if self.collide then self:separate() end
end

function W2:setMode(mode)
    local tx, ty = self:unproject(self.camx, self.camy)
    self.mode = mode == "iso" and "iso" or "top"
    self:centerOn(tx, ty)
    for i in pairs(self.built.at) do self:dropChunk(i) end
    for i in pairs(self.builtTall.at) do self:dropTall(i) end
    self.built, self.builtTall = { at = {}, n = 0 }, { at = {}, n = 0 }
    self.cullDirty, self.dirty = true, true
end

-- units within r tiles of (x, y). want: nil for all, a team, or function(unit). Also returns the nearest and how far it is.
function W2:unitsIn(x, y, r, want)
    if self.hashStamp ~= self.stamp then
        local hash = {}
        for _, u in ipairs(self.units) do
            local k = (math.floor(u.y) // BUCKET) * 4096 + math.floor(u.x) // BUCKET
            local list = hash[k]
            if list then list[#list + 1] = u else hash[k] = { u } end
        end
        self.hash, self.hashStamp = hash, self.stamp
    end
    local found, nearest, near = {}, nil, nil
    local test = type(want) == "function"
    for by = math.max(0, math.floor(y - r) // BUCKET), math.min((self.height - 1) // BUCKET, math.floor(y + r) // BUCKET) do
        for bx = math.max(0, math.floor(x - r) // BUCKET), math.min((self.width - 1) // BUCKET, math.floor(x + r) // BUCKET) do
            for _, u in ipairs(self.hash[by * 4096 + bx] or {}) do
                if not u.dead and (want == nil or (test and want(u)) or (not test and u.team == want)) then
                    local d = (u.x - x) ^ 2 + (u.y - y) ^ 2
                    if d <= r * r then
                        found[#found + 1] = u
                        if not near or d < near then nearest, near = u, d end
                    end
                end
            end
        end
    end
    return found, nearest, near and math.sqrt(near)
end

function W2:pushSight(u)
    local mine = self.fogTeam == nil or u.team == self.fogTeam
    self:push(SET, rawget(u, "_s"), 30, mine and (rawget(u, "_d").sight or self.fogSight) or 0)
end

function W2:pushSources()
    local list = {}
    local function add(x, y, r) list[#list + 1], list[#list + 2], list[#list + 3] = x, y, r end
    for _, b in ipairs(self.buildings) do
        if self.fogTeam == nil or b.team == self.fogTeam then add(b.x + b.w * 0.5, b.y + b.h * 0.5, b.sight or self.fogSight) end
    end
    for _, p in ipairs(self.reveals) do add(p[1], p[2], p[3]) end
    self:push(FOG, 1, #list // 3)
    for i = 1, #list do self:push(list[i]) end
    self.dirty = true
end

-- fog of war: world:fog({ team = "blue", sight = 6 }), world:fog(false)
function W2:fog(o)
    if o == false then
        self.fogOn, self.dirty = false, true
        self:push(FOG, 0, 0)
        return
    end
    o = type(o) == "table" and o or {}
    self.fogOn, self.fogTeam, self.fogSight = true, o.team or self.team, o.sight or 6
    self:pushSources()
    for _, u in ipairs(self.units) do self:pushSight(u) end
end

function W2:setSight(u, r)
    rawget(u, "_d").sight = r
    if self.fogOn then self:pushSight(u) end
end

function W2:reveal(x, y, r)
    self.reveals[#self.reveals + 1] = { x, y, r }
    if self.fogOn then self:pushSources() end
end

-- 2: in sight now, 1: seen before, 0: never seen
function W2:visible(x, y)
    if not self.fogOn then return 2 end
    self:flush()
    return kb.world2dFog(self.layer, math.floor(x), math.floor(y))
end

function W2:miniRect()
    local m = self.mini
    local k = m.size / math.max(self.width, self.height)
    local w = self.width * k
    return m.x or self.vw - w - 8, m.y, w, self.height * k, k
end

function W2:pushMini()
    local x, y = self:miniRect()
    local n, colors = 40, {}
    local function packed(value)
        local c = rgb(value)
        return math.floor(c[1] * 255) * 65536 + math.floor(c[2] * 255) * 256 + math.floor(c[3] * 255)
    end
    for j = 0, n - 1 do
        for i = 0, n - 1 do
            local cell = (j * 2 + 1) * self.height // (n * 2) * self.width + (i * 2 + 1) * self.width // (n * 2)
            local v = self.ground[cell] or self.base or "#3B7A3B"
            local c = 0x6A8F4E
            if v == "water" then c = 0x2F6FB0 elseif v == "road" then c = 0x6B6B70 elseif type(v) == "string" then c = packed(v) end
            colors[j * n + i + 1] = c
        end
    end
    for _, b in ipairs(self.buildings) do
        local i = math.min(n - 1, math.floor((b.x + b.w * 0.5) * n / self.width))
        local j = math.min(n - 1, math.floor((b.y + b.h * 0.5) * n / self.height))
        colors[j * n + i + 1] = packed(b.color)
    end
    self:push(MINI, self.mini.size, x, y, n)
    for i = 1, n * n do self:push(colors[i]) end
    self.miniStale, self.miniAt, self.dirty = false, kb.clock(), true
end

-- world:minimap({ size = 96, x = nil, y = 8 }), world:minimap(false). Tap or drag on it to move the camera.
function W2:minimap(o)
    if o == false then
        self.mini, self.dirty = nil, true
        self:push(MINI, 0, 0, 0, 0)
        return
    end
    o = o or {}
    self.mini = { size = o.size or 96, x = o.x, y = o.y or 8 }
    self:pushMini()
end

function W2:miniTap(sx, sy)
    if not self.mini then return false end
    local x, y, w, h, k = self:miniRect()
    if sx < x or sy < y or sx > x + w or sy > y + h then return false end
    self:centerOn((sx - x) / k, (sy - y) / k)
    return true
end

function W2:destroy()
    if self.cullJob then self.cullJob.cancel() end
    kb.glTileClear(self.layer)
    kb.world2dFree(self.layer)
    self.grid:free()
end

return function(o)
    o = o or {}
    local size = kb.keyboardSize()
    local width, height = clamp(math.floor(o.width or 64), 1, 4096), clamp(math.floor(o.height or 64), 1, 4096)
    local self = setmetatable({
        width = width, height = height, tile = o.tile or 32, mode = o.mode == "iso" and "iso" or "top",
        layer = o.layer or "world2d", collide = o.collide == true, atlas = o.atlas, cols = o.cols or 8, rows = o.rows or 8, team = o.team,
        fps = o.fps or 60, scale = o.scale or 1, clear = o.clear or "#101418",
        minZoom = o.minZoom or 0.4, maxZoom = o.maxZoom or 3, zoom = o.zoom or 1, camx = 0, camy = 0,
        vw = size.width, vh = size.height,
        ground = {}, solid = {}, units = {}, buildings = {}, anims = {}, dirtyChunks = {}, cells = {}, dirtyBuildings = {}, hidden = 0, occlusion = o.occlusion ~= false,
        mapVersion = 0, fieldCount = 0, animIds = {}, animCount = 0,
        out = {}, outn = 0, slots = {}, freeSlots = {}, slotCount = 0, pos = {}, stamp = 0, posStamp = 0, phase = 0, flowFrom = o.flowFrom ~= false and (o.flowFrom or 12),
        queue = {}, queueStart = 1, queueEnd = 0, fingers = {}, count = 0,
        sheets = o.sheets or {}, props = {}, freeProps = {}, propCount = 0,
        relief = o.relief == true, sun = { x = o.sun and o.sun.x or 0.6, y = o.sun and o.sun.y or 0.35 },
        lights = {}, dark = { 1, 1, 1 }, timed = {},
        bodies = {}, triggers = {}, gx = 0, gy = o.gravity or 20,
        levels = {}, top = 0, hard = {}, under = {}, wet = {}, wetCount = 0, grass = o.grass or "#4C8C3F",
    }, W2)
    if self.relief then kb.log(string.format("world2d: relief on, sun %.2f %.2f", self.sun.x, self.sun.y)) end
    self.across = (width + CHUNK - 1) // CHUNK
    self.chunks = self.across * ((height + CHUNK - 1) // CHUNK)
    self.built, self.builtTall, self.reveals = { at = {}, n = 0 }, { at = {}, n = 0 }, {}
    kb.glTileClear(self.layer)
    kb.world2dNew(self.layer, width, height)   -- first: it says no when the phone cannot hold the map
    self.grid = kb.path.grid({ width = width, height = height, cell = 1, x = 0, z = 0 })
    for i = 1, math.min(#self.sheets, 3) do
        self:push(SHEET, i + 1, self.sheets[i].cols or 8, self.sheets[i].rows or 8)
    end
    self:centerOn(width * 0.5, height * 0.5)
    self:step(0)   -- first in the set, so the units are always the first thing uploaded
    return self
end
]==]
    local make
    kb.world2d = { new = function(options)
        if not make then make = assert(load(source, "=world2d"))() end
        return make(options)
    end }
    -- 12.3.0 beta 16: shows a scene made in Plugin Studio. Returns the world and its objects by name.
    kb.world2d.load = function(path, options)
        path = path or "scenes2d/main.json"
        local text = kb.asset(path)
        if not text then error("world2d.load: the mod has no file " .. path) end
        local s = kb.json.decode(text)
        local cells, rows = {}, 1
        local info, picture = kb.asset("atlas/sheet.json"), kb.asset("atlas/sheet.png")
        if info and picture then
            local sheet = kb.json.decode(info)
            rows = sheet.rows or 1
            for i, name in ipairs(sheet.order or {}) do
                if name ~= "" then cells[name] = i end
            end
        else
            picture = nil
        end
        local o = { width = s.width, height = s.height, tile = s.tile, mode = s.mode, grass = s.ground }
        if picture then o.atlas, o.cols, o.rows = picture, 8, rows end
        for k, v in pairs(options or {}) do o[k] = v end
        local world = kb.world2d.new(o)
        local ground = s.ground or "#4C8C3F"
        world.base = ground   -- unpainted tiles take no memory
        for key, value in pairs(s.tiles or {}) do
            local x, y = string.match(key, "^(%d+),(%d+)$")
            if x then
                x, y = tonumber(x), tonumber(y)
                if value == "road" or value == "water" or string.sub(value, 1, 1) == "#" then
                    world:setTile(x, y, value)
                    if value == "water" then world:block(x, y, true) end
                else
                    world:setTile(x, y, cells[value] or ground)
                end
            end
        end
        for key, level in pairs(s.levels or {}) do
            local x, y = string.match(key, "^(%d+),(%d+)$")
            if x then world:setLevel(tonumber(x), tonumber(y), level) end
        end
        local objects = {}
        for _, d in ipairs(s.objects or {}) do
            if d.visible ~= false then
                local cell = cells[d.sprite]
                if d.type == "unit" then
                    -- pre-rendered frames name_00, name_01, ... in neighbouring cells turn with the unit
                    local base = string.match(d.sprite or "", "^(.*)_00$") or d.sprite or ""
                    local first, dirs = cells[base .. "_00"], 0
                    while first and cells[string.format("%s_%02d", base, dirs)] == first + dirs do dirs = dirs + 1 end
                    if dirs == 4 or dirs == 8 or dirs == 16 or dirs == 32 then cell = first else dirs = nil end
                    objects[d.id] = world:unit({ x = d.x, y = d.y, sprite = cell, color = d.color, size = d.size,
                        angle = d.angle, speed = d.speed, turn = true, dirs = dirs })
                elseif d.type == "sprite" then
                    objects[d.id] = world:sprite({ x = d.x, y = d.y, sprite = cell, color = d.color, size = d.size,
                        angle = d.angle, shape = not cell and "rect" or nil })
                elseif d.type == "building" then
                    objects[d.id] = world:building({ x = d.x, y = d.y, w = d.w, h = d.h, tall = d.tall, color = d.color, sprite = cell })
                    if not objects[d.id] then kb.log("world2d.load: no room for " .. tostring(d.id)) end
                elseif d.type == "light" then
                    objects[d.id] = world:light({ x = d.x, y = d.y, radius = d.radius, strength = d.strength, color = d.color })
                end
            end
        end
        if s.ambient and s.ambient ~= "" then world:ambient(s.ambient) end
        kb.log("world2d.load: " .. path .. " loaded")
        return world, objects
    end
end
