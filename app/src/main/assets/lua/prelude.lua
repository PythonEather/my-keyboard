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
