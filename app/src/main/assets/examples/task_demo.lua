--[=[ @plugin
{
  "id": "bench.tasks",
  "name": "Benchmark: tasks",
  "version": "1.0",
  "description": "Runs one heavy job and then six of them on background threads with kb.task, and shows how long each took.",
  "icon": "🧵"
}
]=]

local JOB = [[
kb.onTask(function(input)
  local found, n = 0, 1
  while found < input.primes do
    n = n + 1
    local prime, d = true, 2
    while d * d <= n do
      if n % d == 0 then prime = false break end
      d = d + 1
    end
    if prime then found = found + 1 end
  end
  return { last = n }
end)
]]

local busy = false

local function jobs(count, done)
  local left, t0 = count, kb.clock()
  for _ = 1, count do
    kb.task(JOB, { primes = 20000 }, function(result, err)
      if err then busy = false; kb.toast(err); return end
      left = left - 1
      if left == 0 then done(kb.clock() - t0) end
    end, 60000)
  end
end

kb.on("show", function()
  if busy then return end
  if not kb.supports("task") then kb.toast("This keyboard version has no tasks"); return end
  busy = true
  jobs(1, function(one)
    jobs(6, function(six)
      busy = false
      kb.toast(string.format("1 job: %.0f ms. 6 jobs: %.0f ms (%.1f times faster than one by one)", one, six, one * 6 / math.max(1, six)))
    end)
  end)
end)
