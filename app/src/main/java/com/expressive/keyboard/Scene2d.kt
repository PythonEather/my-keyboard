package com.expressive.keyboard

import org.json.JSONArray
import org.json.JSONObject

/*
 * 12.3.0 beta 16: the 2D and 2.5D scene, scenes2d/main.json. The Studio's Scene tab edits it, kb.world2d.load shows it in the game,
 * and the MCP scene2d tools change it. Positions are tiles. No Android classes here.
 */

internal data class Obj2d(
    val id: String, val type: String, val x: Float, val y: Float,
    val sprite: String = "", val color: String = "#E53935", val size: Float = 1f, val angle: Float = 0f,
    val w: Int = 2, val h: Int = 2, val tall: Float = 32f, val speed: Float = 3f,
    val radius: Float = 4f, val strength: Float = 1f, val visible: Boolean = true
)

internal data class Map2d(
    val iso: Boolean = false, val width: Int = 32, val height: Int = 24, val tile: Int = 32,
    val ground: String = "#4C8C3F", val ambient: String = "",
    /** "x,y" to a colour, "road", "water" or an atlas sprite name. */
    val tiles: Map<String, String> = emptyMap(),
    val objects: List<Obj2d> = emptyList(),
    /** 12.3.0 beta 20: "x,y" to the height of the ground, 1 to 6. 2 or more above a neighbour is a cliff. */
    val levels: Map<String, Int> = emptyMap()
) {
    fun freeId(type: String): String {
        var n = 1
        while (objects.any { it.id == "$type$n" }) n++
        return "$type$n"
    }

    /** [o] kept inside the map and inside sensible limits. */
    fun clean(o: Obj2d): Obj2d {
        val bw = o.w.coerceIn(1, 16)
        val bh = o.h.coerceIn(1, 16)
        val building = o.type == "building"
        val x = if (building) o.x.toInt().coerceIn(0, maxOf(0, width - bw)).toFloat() else o.x.coerceIn(0f, width.toFloat())
        val y = if (building) o.y.toInt().coerceIn(0, maxOf(0, height - bh)).toFloat() else o.y.coerceIn(0f, height.toFloat())
        return o.copy(
            x = x, y = y, w = bw, h = bh, size = o.size.coerceIn(0.1f, 12f), angle = ((o.angle % 360f) + 360f) % 360f,
            tall = o.tall.coerceIn(0f, 512f), speed = o.speed.coerceIn(0f, 30f), radius = o.radius.coerceIn(0.5f, 40f),
            strength = o.strength.coerceIn(0f, 4f)
        )
    }

    fun put(o: Obj2d): Map2d {
        val c = clean(o)
        return copy(objects = if (objects.any { it.id == c.id }) objects.map { if (it.id == c.id) c else it } else objects + c)
    }

    fun remove(id: String): Map2d = copy(objects = objects.filter { it.id != id })

    /** Paints a tile; an empty value takes the paint away. */
    fun paint(x: Int, y: Int, value: String): Map2d {
        if (x !in 0 until width || y !in 0 until height) return this
        val key = "$x,$y"
        if (value.isEmpty()) return if (key in tiles) copy(tiles = tiles - key) else this
        return if (tiles[key] == value) this else copy(tiles = tiles + (key to value))
    }

    fun level(x: Int, y: Int): Int = levels["$x,$y"] ?: 0

    // the functions below name a tile by one number, y * width + x
    fun box(x1: Int, y1: Int, x2: Int, y2: Int): List<Int> {
        val out = ArrayList<Int>()
        for (y in maxOf(0, minOf(y1, y2))..minOf(height - 1, maxOf(y1, y2)))
            for (x in maxOf(0, minOf(x1, x2))..minOf(width - 1, maxOf(x1, x2))) out.add(y * width + x)
        return out
    }

    fun square(x: Int, y: Int, size: Int): List<Int> {
        val from = -(size - 1) / 2
        return box(x + from, y + from, x + from + size - 1, y + from + size - 1)
    }

    /** Along x, then along y (the same shape as world:road), [size] tiles wide. */
    fun line(x1: Int, y1: Int, x2: Int, y2: Int, size: Int): List<Int> {
        val from = -(size - 1) / 2
        val to = from + size - 1
        val across = box(minOf(x1, x2) + from, y1 + from, maxOf(x1, x2) + to, y1 + to)
        val down = box(x2 + from, minOf(y1, y2) + from, x2 + to, maxOf(y1, y2) + to)
        return (across + down).distinct()
    }

    /** Bucket: every touching tile with the same paint (or the same height) as (x, y). */
    fun region(x: Int, y: Int, byLevel: Boolean): List<Int> {
        if (x !in 0 until width || y !in 0 until height) return emptyList()
        fun look(a: Int, b: Int): Any = if (byLevel) level(a, b) else tiles["$a,$b"] ?: ""
        val old = look(x, y)
        val seen = BooleanArray(width * height)
        val out = ArrayList<Int>()
        val stack = ArrayList<Int>()
        fun push(a: Int, b: Int) {
            if (a !in 0 until width || b !in 0 until height || seen[b * width + a] || look(a, b) != old) return
            seen[b * width + a] = true
            stack.add(b * width + a)
        }
        push(x, y)
        while (stack.isNotEmpty()) {
            val at = stack.removeAt(stack.lastIndex)
            out.add(at)
            val a = at % width
            val b = at / width
            push(a - 1, b); push(a + 1, b); push(a, b - 1); push(a, b + 1)
        }
        return out
    }

    /** Puts [value] on every cell: a paint ("" removes it) or a terrain tool from [Scene2d.TERRAIN] except the hill. */
    fun apply(cells: List<Int>, value: String, target: Int): Map2d {
        val paint = LinkedHashMap(tiles)
        val high = LinkedHashMap(levels)
        for (c in cells) {
            val x = c % width
            val y = c / width
            val key = "$x,$y"
            fun set(l: Int) {
                val v = l.coerceIn(0, Scene2d.MAX_LEVEL)
                if (v == 0) high.remove(key) else high[key] = v
            }
            when (value) {
                Scene2d.RAISE -> set(level(x, y) + 1)
                Scene2d.LOWER -> set(level(x, y) - 1)
                Scene2d.LEVEL -> set(target)
                Scene2d.SMOOTH -> {
                    var sum = 0
                    var count = 0
                    for (b in y - 1..y + 1) for (a in x - 1..x + 1) if (a in 0 until width && b in 0 until height) { sum += level(a, b); count++ }
                    set((sum * 2 + count) / (count * 2))
                }
                "" -> paint.remove(key)
                else -> paint[key] = value
            }
        }
        return if (paint == tiles && high == levels) this else copy(tiles = paint, levels = high)
    }

    /** A round hill units can walk up, one level at a time (the same as world:hill). */
    fun hill(cx: Int, cy: Int, brush: Int, top: Int): Map2d {
        if (cx !in 0 until width || cy !in 0 until height) return this
        val peak = top.coerceIn(1, Scene2d.MAX_LEVEL)
        val radius = maxOf(brush.toFloat(), peak * 1.6f)
        val reach = kotlin.math.ceil(radius).toInt()
        val high = LinkedHashMap(levels)
        for (c in box(cx - reach, cy - reach, cx + reach, cy + reach)) {
            val x = c % width
            val y = c / width
            val far = kotlin.math.sqrt(((x - cx) * (x - cx) + (y - cy) * (y - cy)).toFloat())
            val l = kotlin.math.floor(peak * (1f - far / radius) + 0.5f).toInt()
            if (l > level(x, y)) high["$x,$y"] = l
        }
        return if (high == levels) this else copy(levels = high)
    }

    fun resized(newWidth: Int, newHeight: Int): Map2d {
        val nw = newWidth.coerceIn(4, 4096)
        val nh = newHeight.coerceIn(4, 4096)
        fun inside(k: String) = k.substringBefore(',').toInt() < nw && k.substringAfter(',').toInt() < nh
        val next = copy(width = nw, height = nh, tiles = tiles.filterKeys { inside(it) }, levels = levels.filterKeys { inside(it) })
        return next.copy(objects = objects.map { next.clean(it) })
    }
}

internal object Scene2d {
    const val FOLDER = "scenes2d/"
    const val PATH = "scenes2d/main.json"
    const val MAX_OBJECTS = 1000
    const val MAX_LEVEL = 6
    const val RAISE = "+raise"
    const val LOWER = "-lower"
    const val LEVEL = "=level"
    const val SMOOTH = "~smooth"
    const val HILL = "^hill"
    val TERRAIN = listOf(RAISE, LOWER, LEVEL, SMOOTH, HILL)
    val TYPES = listOf("unit", "sprite", "building", "light")
    private val TILE_KEY = Regex("\\d{1,3},\\d{1,3}")

    /** True when the Scene tab is the 2D one: the project has a 2D scene, or it uses kb.world2d and has no 3D scene. */
    fun isProject(stored: String): Boolean {
        val paths = runCatching { PluginPackage.list(stored) }.getOrDefault(emptyList()).map { it.path }
        if (paths.any { it.startsWith(FOLDER) }) return true
        if (paths.any { SceneFile.isScenePath(it) }) return false
        return Atlas.uses(stored)
    }

    fun toJson(m: Map2d): String {
        val tiles = JSONObject()
        for ((k, v) in m.tiles) tiles.put(k, v)
        val objects = JSONArray()
        for (o in m.objects) {
            objects.put(
                JSONObject().put("id", o.id).put("type", o.type).put("x", o.x.toDouble()).put("y", o.y.toDouble())
                    .put("sprite", o.sprite).put("color", o.color).put("size", o.size.toDouble()).put("angle", o.angle.toDouble())
                    .put("w", o.w).put("h", o.h).put("tall", o.tall.toDouble()).put("speed", o.speed.toDouble())
                    .put("radius", o.radius.toDouble()).put("strength", o.strength.toDouble()).put("visible", o.visible)
            )
        }
        return JSONObject().put("format", "kb-scene2d").put("version", 1).put("mode", if (m.iso) "iso" else "top")
            .put("width", m.width).put("height", m.height).put("tile", m.tile).put("ground", m.ground).put("ambient", m.ambient)
            .put("tiles", tiles).put("objects", objects)
            .put("levels", JSONObject().also { for ((k, v) in m.levels) it.put(k, v) }).toString(1)
    }

    fun parse(text: String): Map2d? = runCatching {
        val j = JSONObject(text)
        require(j.optString("format") == "kb-scene2d")
        var map = Map2d(
            iso = j.optString("mode") == "iso", width = j.optInt("width", 32).coerceIn(4, 4096),
            height = j.optInt("height", 24).coerceIn(4, 4096), tile = j.optInt("tile", 32).coerceIn(8, 128),
            ground = j.optString("ground", "#4C8C3F"), ambient = j.optString("ambient", "")
        )
        val tiles = LinkedHashMap<String, String>()
        j.optJSONObject("tiles")?.let { t -> for (k in t.keys()) if (TILE_KEY.matches(k)) tiles[k] = t.getString(k) }
        val levels = LinkedHashMap<String, Int>()
        j.optJSONObject("levels")?.let { t ->
            for (k in t.keys()) if (TILE_KEY.matches(k)) t.optInt(k).coerceIn(0, MAX_LEVEL).let { if (it > 0) levels[k] = it }
        }
        map = map.copy(tiles = tiles, levels = levels)
        val list = j.optJSONArray("objects") ?: JSONArray()
        val objects = ArrayList<Obj2d>()
        for (i in 0 until minOf(list.length(), MAX_OBJECTS)) {
            val o = list.getJSONObject(i)
            val type = o.optString("type")
            val id = o.optString("id")
            if (type !in TYPES || id.isBlank() || objects.any { it.id == id }) continue
            objects.add(map.clean(read(o, Obj2d(id, type, 0f, 0f))))
        }
        map.copy(objects = objects)
    }.getOrNull()

    /** [base] with every field that [o] names. */
    fun read(o: JSONObject, base: Obj2d): Obj2d {
        fun f(key: String, def: Float) = o.optDouble(key, def.toDouble()).toFloat().let { if (it.isFinite()) it else def }
        return base.copy(
            x = f("x", base.x), y = f("y", base.y), sprite = o.optString("sprite", base.sprite), color = o.optString("color", base.color),
            size = f("size", base.size), angle = f("angle", base.angle), w = o.optInt("w", base.w), h = o.optInt("h", base.h),
            tall = f("tall", base.tall), speed = f("speed", base.speed), radius = f("radius", base.radius),
            strength = f("strength", base.strength), visible = o.optBoolean("visible", base.visible)
        )
    }

    fun load(stored: String): Map2d? = runCatching { PluginPackage.read(stored, PATH) }.getOrNull()?.let { parse(it) }

    fun save(stored: String, m: Map2d): String = PluginPackage.putAll(stored, listOf(PATH to toJson(m).toByteArray(Charsets.UTF_8)))

    private fun starter(iso: Boolean): Map2d {
        var m = Map2d(iso = iso, width = 32, height = 24)
        for (x in 0 until 32) m = m.paint(x, 12, "road")
        for (x in 3..7) for (y in 3..6) m = m.paint(x, y, "water")
        return m.put(Obj2d("building1", "building", 12f, 7f, color = "#8D99A6", w = 3, h = 3, tall = 48f))
            .put(Obj2d("building2", "building", 18f, 7f, color = "#C08A4E", w = 3, h = 3, tall = 32f))
            .put(Obj2d("unit1", "unit", 14.5f, 14.5f, color = "#1E88E5", size = 1f))
    }

    private fun script(title: String): String = """-- ${title.replace("\n", " ")}: the map is scenes2d/main.json.
-- Edit it in Plugin Studio (Scene tab), then tap Save & Run.
local world, objects, timer, last
local open = false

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
  world:update(math.min((now - last) / 1000, 0.1))
  last = now
  timer = setTimeout(loop, 16)
end

local function start()
  if not open then return end
  stop()
  -- objects["unit1"] is the object with that name in the Studio
  world, objects = kb.world2d.load("scenes2d/main.json")
  kb.captureTouches(true)
  kb.overlay({ world:element() })
  last = kb.clock()
  loop()
end

kb.on("touch", function(e)
  if world then world:touch(e) end
end)
kb.addButton({ title = "Play", icon = "🗺", toolbar = true, onClick = function() kb.screenOpen({ keys = false }) end })
kb.on("screen", function(e)
  open = e.open
  if e.open then setTimeout(start, 400) else stop() end
end)
kb.on("hide", function() open = false; stop() end)
"""

    /** The stored JSON of a new 2D (top view) or 2.5D (isometric) project. kb.world2d is Lua only. */
    fun newProject(id: String, name: String, iso: Boolean): String {
        fun b64(t: String) = java.util.Base64.getEncoder().encodeToString(t.toByteArray(Charsets.UTF_8))
        val files = JSONObject().put(PATH, b64(toJson(starter(iso))))
            .put("README.md", b64("# $name\n\nA ${if (iso) "2.5D" else "2D"} PocketLight project.\n\n- Scene tab: the map (scenes2d/main.json).\n- Atlas button: draw sprites, then Pack sheet.\n- Save & Run, then Play.\n"))
        return JSONObject().put("id", id).put("name", name).put("version", "0.1.0")
            .put("description", "${if (iso) "2.5D" else "2D"} map made in PocketLight")
            .put("scriptEngine", "lua").put("engine", PocketLightContract.ENGINE)
            .put("permissions", JSONArray().put("screen")).put("display", "landscape")
            .put("script", script(name)).put("files", files).toString()
    }
}
