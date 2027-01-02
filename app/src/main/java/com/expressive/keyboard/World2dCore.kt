package com.expressive.keyboard

/*
 * 12.3.0 beta 7: the units of kb.world2d. Walking along paths and flow fields, animation and the sprite lists are done here;
 * the script only gives orders. The script sends what changed as one flat list of numbers ([sync]), then asks for a [step].
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
class World2dCore(val width: Int, val height: Int) {

    private class Field(val dist: IntArray, val near: Int, val version: Int) {
        /** next cell downhill: -2 not looked up yet, -1 none */
        val next = IntArray(dist.size) { -2 }
    }

    private class Anim(val fps: Double, val loop: Boolean, val frames: IntArray)

    private class Walker {
        var alive = false
        var x = 0.0
        var y = 0.0
        var t = 0.0
        var speed = 3.0
        var size = 0.8
        var r = 1f
        var g = 1f
        var b = 1f
        var sprite = 0
        var idle = 0
        var walk = 0
        var frame = 0
        var selected = false
        var moving = false
        var left = false
        var field: Field? = null
        var asked = false
        var path: DoubleArray? = null
        var at = 0
        /** the cell centre this unit was last ordered to, NaN when its path is known or it has none */
        var spotX = Double.NaN
        var spotY = Double.NaN
        /** look: angle in radians ([angled] = the script set one), [turn] = face the way it walks, tint, alpha, sheet */
        var angle = 0.0
        var angled = false
        var turn = false
        var dirs = 0
        var tr = 1f
        var tg = 1f
        var tb = 1f
        var alpha = 1f
        var sheet = 1
        /** 12.3.0 beta 13: height above the ground in tiles, and the bar above the unit (0..1, below 0: none) */
        var lift = 0.0
        var bar = -1.0
        /** how far it sees in fog, in tiles; 0: it is hidden where nobody sees */
        var sight = 0.0
    }

    /** A free picture (kb.world2d sprite). [parent] is a unit slot or -1; then x and y are an offset from that unit. */
    private class Prop {
        var alive = false
        var parent = -1
        var x = 0.0
        var y = 0.0
        var w = 1.0
        var h = 1.0
        var angle = 0.0
        var r = 1f
        var g = 1f
        var b = 1f
        var alpha = 1f
        var frame = 0
        var sheet = 1
        var flags = 0
        var lift = 0.0
    }

    /**
     * One drawn frame: 4 numbers per sprite in [rect], [uv] and [color], 1 in [z]. The arrays have room in steps of [BLOCK] sprites,
     * only the first [count] sprites are drawn. [POOL] sets are used in turn, so a set is written again only [POOL] frames later,
     * long after the GL thread has copied it to the GPU.
     */
    class Sprites(val rect: FloatArray, val uv: FloatArray, val color: FloatArray, val z: FloatArray, val extra: FloatArray) {
        var count = 0
    }

    class View(
        val camx: Double, val camy: Double, val zoom: Double, val vw: Double, val vh: Double,
        val tile: Double, val iso: Boolean, val cols: Int, val rows: Int, val atlas: Boolean,
        /** selection box in screen units (x1, y1, x2, y2), or null */
        val box: DoubleArray?,
        /** 12.3.0 beta 13: units cast shadows, [sunx] and [suny] are how far one tile of height throws them */
        val relief: Boolean = false, val sunx: Double = 0.6, val suny: Double = 0.35,
    )

    /** [soft] are the see-through sprites, far to near; null when there are none. Both are only new when [sprites] is not null. */
    class Result(val needPath: IntArray, val arrived: IntArray, val sprites: Sprites?, val soft: Sprites?)

    private val solid = BooleanArray(width * height)
    /** 12.3.0 beta 14: terrain. A level is [STEP] tiles high; units on a road walk faster. */
    private val levels = IntArray(width * height)
    private val roads = BooleanArray(width * height)
    private var raised = 0
    private var mapVersion = 0
    private var walkers = ArrayList<Walker>()
    private val fields = HashMap<Int, Field>()
    private val anims = HashMap<Int, Anim>()
    private var dirty = true

    private var rect = FloatArray(64)
    private var uvs = FloatArray(64)
    private var colors = FloatArray(64)
    private var depths = FloatArray(16)
    private var count = 0
    private val pool = arrayOfNulls<Sprites>(POOL)
    private var turn = 0
    private var extras = FloatArray(64)
    private var softs = BooleanArray(16)
    private var softCount = 0
    private val softPool = arrayOfNulls<Sprites>(POOL)
    private val props = ArrayList<Prop>()

    // the kept sprites of the props without a parent, see stillProps
    private var stillStamp = 0
    private var keptStamp = -1
    private val keptView = DoubleArray(12)
    private val nowView = DoubleArray(12)
    private var keptCount = 0
    private var keptSoft = 0
    private var keptRect = FloatArray(0)
    private var keptUvs = FloatArray(0)
    private var keptColors = FloatArray(0)
    private var keptExtras = FloatArray(0)
    private var keptDepths = FloatArray(0)
    private var keptSofts = BooleanArray(0)

    private var fogOn = false
    /** per cell: 0 never seen, 1 seen before, 2 in sight now */
    private var fog = ByteArray(0)
    /** things that stand still and see: x, y, radius */
    private var sources = DoubleArray(0)
    private var fogWait = 0.0
    private var miniSize = 0.0
    private var miniX = 0.0
    private var miniY = 0.0
    private var miniN = 0
    private var mini = IntArray(0)

    fun fogAt(x: Int, y: Int): Int =
        if (!fogOn) 2 else if (x < 0 || y < 0 || x >= width || y >= height) 0 else fog[y * width + x].toInt()

    private fun hidden(u: Walker) = fogOn && u.sight <= 0.0 && fogAt(u.x.toInt(), u.y.toInt()) != 2

    private fun see(x: Double, y: Double, r: Double) {
        if (r <= 0.0) return
        for (cy in maxOf(0, (y - r).toInt())..minOf(height - 1, (y + r).toInt())) {
            val dy = cy + 0.5 - y
            val half = r * r - dy * dy
            if (half < 0) continue
            val s = Math.sqrt(half)
            val a = maxOf(0, Math.ceil(x - s - 0.5).toInt())
            val b = minOf(width - 1, Math.floor(x + s - 0.5).toInt())
            if (a <= b) fog.fill(2.toByte(), cy * width + a, cy * width + b + 1)
        }
    }

    private fun look() {
        for (i in fog.indices) if (fog[i] > 1) fog[i] = 1
        for (u in walkers) if (u.alive) see(u.x, u.y, u.sight)
        var i = 0
        while (i + 2 < sources.size) { see(sources[i], sources[i + 1], sources[i + 2]); i += 3 }
    }
    private val sheetCols = IntArray(MAX_SHEETS + 1)
    private val sheetRows = IntArray(MAX_SHEETS + 1)

    private fun walker(slot: Int): Walker {
        require(slot in 0 until MAX_UNITS) { "world2d: at most $MAX_UNITS units" }
        while (walkers.size <= slot) walkers.add(Walker())
        return walkers[slot]
    }

    /** Records one after another, each starts with its kind. */
    fun sync(data: DoubleArray) {
        var i = 0
        fun next(): Double = data[i++]
        fun int(): Int = next().toInt()
        while (i < data.size) {
            when (val kind = int()) {
                CELL -> {
                    val cell = int()
                    val on = int() != 0
                    if (cell in solid.indices) { solid[cell] = on; mapVersion++ }
                }
                TERRAIN -> {
                    stillStamp++
                    val cell = int()
                    val level = int()
                    val road = int() != 0
                    if (cell in levels.indices) {
                        if (levels[cell] > 0) raised--
                        if (level > 0) raised++
                        levels[cell] = level
                        roads[cell] = road
                    }
                }
                UNIT -> {
                    val u = walker(int())
                    u.alive = true
                    u.x = next(); u.y = next(); u.speed = next(); u.size = next()
                    u.r = next().toFloat(); u.g = next().toFloat(); u.b = next().toFloat()
                    u.sprite = int(); u.idle = int(); u.walk = int(); u.selected = int() != 0
                    u.t = 0.0; u.frame = u.sprite; u.moving = false; u.left = false
                    u.field = null; u.asked = false; u.path = null; u.at = 0
                    u.spotX = Double.NaN; u.spotY = Double.NaN
                    u.angle = 0.0; u.angled = false; u.turn = false; u.dirs = 0
                    u.tr = 1f; u.tg = 1f; u.tb = 1f; u.alpha = 1f; u.sheet = 1
                    u.lift = 0.0; u.bar = -1.0
                }
                LOOK -> {
                    val u = walker(int())
                    val degrees = next()
                    u.angled = int() != 0
                    if (u.angled) u.angle = Math.toRadians(degrees)
                    u.tr = next().toFloat(); u.tg = next().toFloat(); u.tb = next().toFloat()
                    u.alpha = next().toFloat().coerceIn(0f, 1f)
                    u.sheet = int().coerceIn(1, MAX_SHEETS)
                    val turning = int()
                    u.turn = turning != 0
                    u.dirs = if (turning > 1) turning else 0
                    u.lift = next()
                    u.bar = next()
                }
                PROP -> {
                    stillStamp++
                    val p = prop(int())
                    p.alive = true
                    p.parent = int()
                    p.x = next(); p.y = next(); p.w = next(); p.h = next()
                    p.angle = Math.toRadians(next())
                    p.r = next().toFloat(); p.g = next().toFloat(); p.b = next().toFloat()
                    p.alpha = next().toFloat().coerceIn(0f, 1f)
                    p.frame = int()
                    val sheet = int()
                    p.flags = int()
                    // a letter keeps its dots in frame and sheet
                    p.sheet = if (p.flags and GLYPH != 0) sheet else sheet.coerceIn(1, MAX_SHEETS)
                    p.lift = next()
                }
                PROP_GONE -> {
                    prop(int()).alive = false
                    stillStamp++
                }
                SHEET -> {
                    stillStamp++
                    val id = int()
                    val cols = int()
                    val rows = int()
                    if (id in 2..MAX_SHEETS) { sheetCols[id] = cols.coerceAtLeast(1); sheetRows[id] = rows.coerceAtLeast(1) }
                }
                REMOVE -> {
                    val u = walker(int())
                    u.alive = false; u.field = null; u.path = null
                    u.spotX = Double.NaN; u.spotY = Double.NaN
                }
                SET -> {
                    val u = walker(int())
                    val what = int()
                    val v = next()
                    when (what) {
                        1 -> u.x = v
                        2 -> u.y = v
                        3 -> u.speed = v
                        4 -> u.size = v
                        6 -> u.sprite = v.toInt()
                        7 -> u.idle = v.toInt()
                        8 -> u.walk = v.toInt()
                        9 -> u.selected = v != 0.0
                        30 -> u.sight = v
                    }
                }
                COLOR -> {
                    val u = walker(int())
                    u.r = next().toFloat(); u.g = next().toFloat(); u.b = next().toFloat()
                }
                PATH -> {
                    val u = walker(int())
                    val n = int()
                    u.path = if (n > 0) DoubleArray(n * 2) { next() } else null
                    u.at = 0
                    u.spotX = Double.NaN; u.spotY = Double.NaN
                    if (n > 0) u.field = null
                }
                FOLLOW -> {
                    val u = walker(int())
                    u.field = fields[int()]
                    u.asked = false
                    if (u.field == null) { u.spotX = Double.NaN; u.spotY = Double.NaN }
                }
                FIELD -> {
                    val id = int()
                    val source = int()
                    val spots = IntArray(int()) { int() }
                    flow(id, source, spots)
                }
                ANIM -> {
                    val id = int()
                    val fps = next()
                    val loop = int() != 0
                    anims[id] = Anim(fps, loop, IntArray(int()) { int() })
                }
                FOG -> {
                    stillStamp++
                    val on = int() != 0
                    val count = int()
                    sources = DoubleArray(count * 3) { next() }
                    if (!on) fog = ByteArray(0) else if (fog.size != width * height) fog = ByteArray(width * height)
                    fogOn = on
                    fogWait = 0.0
                }
                MINI -> {
                    miniSize = next()
                    miniX = next()
                    miniY = next()
                    miniN = int()
                    mini = IntArray(miniN * miniN) { int() }
                }
                else -> throw IllegalArgumentException("world2d: unknown record $kind")
            }
            dirty = true
        }
        prune()
    }

    private fun prop(slot: Int): Prop {
        require(slot in 0 until MAX_PROPS) { "world2d: at most $MAX_PROPS sprites" }
        while (props.size <= slot) props.add(Prop())
        return props[slot]
    }

    /** A field no unit follows is not needed any more. */
    private fun prune() {
        if (fields.size > 4) {
            val used = walkers.mapNotNullTo(HashSet()) { if (it.alive) it.field else null }
            fields.values.retainAll(used)
        }
    }

    /**
     * 12.3.0 beta 11: a move order for the units in [slots]. Each gets its own free cell around the target, so a group does not
     * pile up on one spot. A group of [flowFrom] or more (0: never) follows one flow field, numbered [fieldId].
     * Returns the number of units given a cell (the first ones of [slots]), 1 or 0 for "they follow the field" and,
     * without a field only, x and y of each cell: the script then asks for their paths.
     */
    fun order(tx: Double, ty: Double, flowFrom: Int, fieldId: Int, slots: IntArray): DoubleArray {
        val mine = BooleanArray(walkers.size)
        for (slot in slots) if (slot in mine.indices) mine[slot] = true
        // cells where the other units stand or are going
        val taken = BooleanArray(width * height)
        for ((slot, u) in walkers.withIndex()) {
            if (!u.alive || mine[slot]) continue
            var x = u.x
            var y = u.y
            val path = u.path
            if (!u.spotX.isNaN()) { x = u.spotX; y = u.spotY }
            else if (path != null) { x = path[path.size - 2]; y = path[path.size - 1] }
            taken[cellOf(x, y)] = true
        }
        val start = cellOf(tx, ty)
        val open = IntArray(width * height)
        val seen = BooleanArray(width * height)
        val spots = IntArray(slots.size)
        var head = 0
        var tail = 0
        var found = 0
        fun visit(cell: Int) {
            if (!seen[cell]) { seen[cell] = true; open[tail++] = cell }
        }
        visit(start)
        while (head < tail && found < slots.size) {
            val cell = open[head++]
            val x = cell % width
            val y = cell / width
            if (!solid[cell] && !taken[cell]) spots[found++] = cell
            if (x < width - 1) visit(cell + 1)
            if (x > 0) visit(cell - 1)
            if (y < height - 1) visit(cell + width)
            if (y > 0) visit(cell - width)
        }
        val grouped = flowFrom > 0 && found >= flowFrom
        if (grouped) flow(fieldId, spots[0], spots.copyOf(found))
        val out = DoubleArray(2 + if (grouped) 0 else found * 2)
        out[0] = found.toDouble()
        out[1] = if (grouped) 1.0 else 0.0
        for (i in 0 until found) {
            val u = walker(slots[i])
            u.spotX = spots[i] % width + 0.5
            u.spotY = spots[i] / width + 0.5
            u.asked = false
            if (grouped) { u.field = fields[fieldId]; u.path = null; u.at = 0 }
            else {
                u.field = null
                out[2 + i * 2] = u.spotX
                out[3 + i * 2] = u.spotY
            }
        }
        dirty = true
        if (grouped) prune()
        return out
    }

    /** One breadth-first search for a whole group. */
    private fun flow(id: Int, source: Int, spots: IntArray) {
        val dist = IntArray(width * height) { -1 }
        if (source !in dist.indices) return
        val queue = IntArray(width * height)
        var head = 0
        var tail = 0
        dist[source] = 0
        queue[tail++] = source
        fun visit(cell: Int, d: Int) {
            if (!solid[cell] && dist[cell] < 0) { dist[cell] = d; queue[tail++] = cell }
        }
        while (head < tail) {
            val cell = queue[head++]
            val x = cell % width
            val y = cell / width
            val d = dist[cell] + 1
            if (x > 0) visit(cell - 1, d)
            if (x < width - 1) visit(cell + 1, d)
            if (y > 0) visit(cell - width, d)
            if (y < height - 1) visit(cell + width, d)
        }
        var near = 0
        for (s in spots) if (s in dist.indices) near = maxOf(near, dist[s])
        fields[id] = Field(dist, near + 1, mapVersion)
    }

    private fun cellOf(x: Double, y: Double): Int =
        y.toInt().coerceIn(0, height - 1) * width + x.toInt().coerceIn(0, width - 1)

    private fun downhill(f: Field, cell: Int): Int {
        val known = f.next[cell]
        if (known != -2) return known
        val x = cell % width
        val y = cell / width
        var best = if (f.dist[cell] < 0) Int.MAX_VALUE else f.dist[cell]
        var found = -1
        for (k in 0 until 8) {
            val nx = x + AROUND_X[k]
            val ny = y + AROUND_Y[k]
            if (nx < 0 || ny < 0 || nx >= width || ny >= height) continue
            val far = f.dist[ny * width + nx]
            // a diagonal step does not cut a solid corner
            if (far >= 0 && far < best && !solid[y * width + nx] && !solid[ny * width + x]) { best = far; found = ny * width + nx }
        }
        f.next[cell] = found
        return found
    }

    /** x and y of the cell a unit was ordered to, NaN when it has none. */
    fun spot(slot: Int): DoubleArray = walker(slot).let { doubleArrayOf(it.spotX, it.spotY) }

    /** x and y of one unit. */
    fun position(slot: Int): DoubleArray = walker(slot).let { doubleArrayOf(it.x, it.y) }

    /** x, y, moving, facing left: 4 numbers per slot. */
    fun positions(): DoubleArray {
        val out = DoubleArray(walkers.size * 4)
        for ((i, u) in walkers.withIndex()) {
            out[i * 4] = u.x
            out[i * 4 + 1] = u.y
            out[i * 4 + 2] = if (u.moving) 1.0 else 0.0
            out[i * 4 + 3] = if (u.left) 1.0 else 0.0
        }
        return out
    }

    /** Moves every unit by [dt] seconds; the sprites are null when nothing on screen changed (and [redraw] is false). */
    fun step(dt: Double, view: View, redraw: Boolean): Result {
        var need = IntArray(0)
        var needs = 0
        var done = IntArray(0)
        var dones = 0
        for (slot in walkers.indices) {
            val u = walkers[slot]
            if (!u.alive) continue
            val f = u.field
            if (f != null && !u.asked) {
                val d = f.dist[cellOf(u.x, u.y)]
                if (d < 0 || d <= f.near || f.version != mapVersion) {
                    u.asked = true
                    if (!u.spotX.isNaN()) {
                        if (needs == need.size) need = need.copyOf(maxOf(16, needs * 2))
                        need[needs++] = slot
                    }
                }
            }
            if (walk(u, dt, view.iso)) {
                if (dones == done.size) done = done.copyOf(maxOf(16, dones * 2))
                done[dones++] = slot
            }
            u.t += dt
            val frame = frameOf(u)
            if (frame != u.frame) { u.frame = frame; dirty = true }
        }
        if (fogOn) {
            fogWait -= dt
            if (fogWait <= 0.0) { fogWait = 0.2; look(); dirty = true; stillStamp++ }
        }
        val sprites = if (dirty || redraw) draw(view) else null
        dirty = false
        val soft = if (sprites != null && softCount > 0) publishSoft() else null
        return Result(need.copyOf(needs), done.copyOf(dones), sprites, soft)
    }

    /** True when the unit's path is finished with. */
    private fun walk(u: Walker, dt: Double, iso: Boolean): Boolean {
        val f = u.field
        val path = u.path
        var next = if (f != null) downhill(f, cellOf(u.x, u.y)) else -1
        fun there() = if (f != null) next >= 0 else path != null && u.at * 2 + 1 < path.size
        if (!there()) {
            if (!u.moving) return false
            u.path = null; u.moving = false; u.t = 0.0; dirty = true
            return true
        }
        var far = u.speed * dt * (if (roads[cellOf(u.x, u.y)]) ROAD_SPEED else 1.0)
        while (there() && far > 0) {
            val px = if (f != null) next % width + 0.5 else path!![u.at * 2]
            val py = if (f != null) next / width + 0.5 else path!![u.at * 2 + 1]
            val dx = px - u.x
            val dy = py - u.y
            val d = Math.sqrt(dx * dx + dy * dy)
            val side = if (iso) dx - dy else dx
            if (Math.abs(side) > 0.01) u.left = side < 0
            if (u.turn && d > 0.01) u.angle = Math.atan2(if (iso) (dx + dy) * 0.5 else dy, side)
            if (d <= far) {
                u.x = px; u.y = py; far -= d
                if (f != null) next = downhill(f, cellOf(u.x, u.y)) else u.at++
            } else {
                u.x += dx / d * far; u.y += dy / d * far; far = 0.0
            }
        }
        u.moving = true
        dirty = true
        if (f == null && !there()) {
            u.path = null; u.moving = false; u.t = 0.0
            return true
        }
        return false
    }

    private fun frameOf(u: Walker): Int {
        val anim = anims[if (u.moving && u.walk != 0) u.walk else u.idle] ?: return u.sprite
        val n = anim.frames.size
        if (n == 0) return u.sprite
        var i = (u.t * anim.fps).toInt()
        i = if (anim.loop) i % n else minOf(i, n - 1)
        return anim.frames[maxOf(i, 0)]
    }

    /** Height of the ground at a point in tiles, smooth between cell centres. */
    private fun groundAt(x: Double, y: Double): Double {
        if (raised == 0) return 0.0
        val cx = (x - 0.5).coerceIn(0.0, width - 1.0)
        val cy = (y - 0.5).coerceIn(0.0, height - 1.0)
        val x0 = cx.toInt()
        val y0 = cy.toInt()
        val x1 = minOf(x0 + 1, width - 1)
        val y1 = minOf(y0 + 1, height - 1)
        val fx = cx - x0
        val fy = cy - y0
        val north = levels[y0 * width + x0] * (1 - fx) + levels[y0 * width + x1] * fx
        val south = levels[y1 * width + x0] * (1 - fx) + levels[y1 * width + x1] * fx
        return (north * (1 - fy) + south * fy) * STEP
    }

    private fun sprite(
        x: Double, y: Double, w: Double, h: Double, z: Double, r: Float, g: Float, b: Float, kind: Float,
        u0: Float = 0f, v0: Float = 1f, u1: Float = 1f, v1: Float = 0f,
        angle: Double = 0.0, alpha: Float = 1f, sheet: Int = 1, soft: Boolean = false, add: Boolean = false, unlit: Boolean = false,
    ) {
        if (count == depths.size) grow()
        val a = count * 4
        rect[a] = x.toFloat(); rect[a + 1] = y.toFloat(); rect[a + 2] = w.toFloat(); rect[a + 3] = h.toFloat()
        uvs[a] = u0; uvs[a + 1] = v0; uvs[a + 2] = u1; uvs[a + 3] = v1
        colors[a] = r; colors[a + 1] = g; colors[a + 2] = b; colors[a + 3] = kind
        extras[a] = angle.toFloat(); extras[a + 1] = alpha; extras[a + 2] = (sheet - 1).toFloat(); extras[a + 3] = ((if (soft) 1 else 0) + (if (add) 2 else 0) + (if (unlit) 4 else 0)).toFloat()
        depths[count] = z.toFloat()
        softs[count] = soft
        if (soft) softCount++
        count++
    }

    private fun grow() {
        val room = depths.size * 2
        depths = depths.copyOf(room)
        rect = rect.copyOf(room * 4)
        uvs = uvs.copyOf(room * 4)
        colors = colors.copyOf(room * 4)
        extras = extras.copyOf(room * 4)
        softs = softs.copyOf(room)
    }

    private fun sheetReady(v: View, sheet: Int): Boolean = if (sheet == 1) v.atlas else sheetCols[sheet] > 0

    /** One cell of a picture sheet, centred on ([cx], [cy]). The sheet must be ready. */
    private fun picture(
        v: View, cx: Double, cy: Double, w: Double, h: Double, z: Double, frame: Int, sheet: Int, flip: Boolean,
        r: Float, g: Float, b: Float, angle: Double, alpha: Float, soft: Boolean, add: Boolean = false,
    ) {
        val cols = if (sheet == 1) v.cols else sheetCols[sheet]
        val rows = if (sheet == 1) v.rows else sheetRows[sheet]
        val i = frame - 1
        val col = i % cols
        val row = i / cols
        val e = 0.002
        var u0 = ((col + e) / cols).toFloat()
        var u1 = ((col + 1 - e) / cols).toFloat()
        if (flip) u0 = u1.also { u1 = u0 }
        sprite(
            cx - w * 0.5, cy - h * 0.5, w, h, z, r, g, b, 1f, u0, (1 - (row + e) / rows).toFloat(), u1, (1 - (row + 1 - e) / rows).toFloat(),
            angle, alpha, sheet, soft, add, add,
        )
    }

    private fun screenX(v: View, x: Double, y: Double): Double = if (v.iso) (x - y) * v.tile else x * v.tile

    private fun screenY(v: View, x: Double, y: Double): Double = if (v.iso) (x + y) * v.tile * 0.5 else y * v.tile

    private fun depthOf(v: View, x: Double, y: Double): Double = 0.6 - 1.2 * (if (v.iso) (x + y) / (width + height) else y / height)

    private fun draw(v: View): Sprites {
        count = 0
        softCount = 0
        val t = v.tile
        val halfw = v.vw * 0.5 / v.zoom + t * 2
        val halfh = v.vh * 0.5 / v.zoom + t * 2
        for (u in walkers) {
            if (!u.alive || u.alpha <= 0f || hidden(u)) continue
            val px = screenX(v, u.x, u.y)
            val hill = groundAt(u.x, u.y)
            val ground = screenY(v, u.x, u.y) - hill * t
            val py = ground - u.lift * t
            if (Math.abs(px - v.camx) >= halfw || Math.abs(py - v.camy) >= halfh + Math.abs(u.lift) * t) continue
            val s = u.size * t
            val z = depthOf(v, u.x, u.y)
            // on a hill the shadow and the ring must be just in front of the raised ground
            val row = 1.2 / (if (v.iso) width + height else height)
            val shadowZ = if (hill > 0.0) z + 0.1 * row else SHADOW_Z
            if (u.selected) {
                val rx = s * 0.65
                val ry = if (v.iso) s * 0.35 else s * 0.65
                sprite(px - rx, ground - ry, rx * 2, ry * 2, if (hill > 0.0) z + 0.05 * row else z + 0.004, 1f, 235f / 255f, 59f / 255f, 3f)
            }
            var top = if (v.iso) py - s else py - s * 0.5
            val soft = u.alpha < 1f
            if (v.relief) {
                // the shadow is the unit's own picture in black, thrown further the higher it flies
                val far = t * (0.18 * u.size + u.lift)
                val sx = px + v.sunx * far
                val sy = ground + v.suny * far - (if (v.iso) s * 0.5 else 0.0)
                if (u.frame > 0 && sheetReady(v, u.sheet)) {
                    val rotates = u.dirs == 0 && (u.turn || u.angled)
                    picture(v, sx, sy, s, s, shadowZ, facing(u), u.sheet, u.dirs == 0 && u.left && !rotates, 0f, 0f, 0f, if (rotates) u.angle else 0.0, 0.38f * u.alpha, true)
                } else {
                    sprite(sx - s * 0.4, sy - s * 0.4, s * 0.8, s * 0.8, shadowZ, 0f, 0f, 0f, 2f, alpha = 0.38f * u.alpha, soft = true)
                }
            }
            if (u.bar >= 0.0) {
                val bw = s * 0.9
                val bh = maxOf(t * 0.1, 3.0)
                val bx = px - bw * 0.5
                val by = top - bh * 1.8
                val f = u.bar.coerceIn(0.0, 1.0)
                val red = if (f > 0.5) 0.3f else 1f
                val green = if (f > 0.25) (if (f > 0.5) 0.95f else 0.76f) else 0.23f
                sprite(bx - 1.5, by - 1.5, bw + 3, bh + 3, -0.938, 0.05f, 0.05f, 0.07f, 0f, unlit = true)
                if (f > 0.0) sprite(bx, by, bw * f, bh, -0.94, red, green, if (f > 0.5) 0.42f else 0.2f, 0f, unlit = true)
            }
            if (u.frame > 0 && sheetReady(v, u.sheet)) {
                val rotates = u.dirs == 0 && (u.turn || u.angled)
                picture(v, px, top + s * 0.5, s, s, z, facing(u), u.sheet, u.dirs == 0 && u.left && !rotates, u.tr, u.tg, u.tb, if (rotates) u.angle else 0.0, u.alpha, soft)
            } else {
                if (u.moving) top -= Math.abs(Math.sin(u.t * 12)) * s * 0.12
                sprite(px - s * 0.4, top + s * 0.1, s * 0.8, s * 0.8, z, u.r, u.g, u.b, 2f, alpha = u.alpha, soft = soft)
            }
        }
        stillProps(v, halfw, halfh)
        for (p in props) if (p.parent >= 0) drawProp(v, p, halfw, halfh)
        if (fogOn) drawFog(v)
        if (miniSize > 0.0 && miniN > 0) drawMini(v)
        val box = v.box
        if (box != null) {
            var ax = (box[0] - v.vw * 0.5) / v.zoom + v.camx
            var ay = (box[1] - v.vh * 0.5) / v.zoom + v.camy
            var bx = (box[2] - v.vw * 0.5) / v.zoom + v.camx
            var by = (box[3] - v.vh * 0.5) / v.zoom + v.camy
            if (ax > bx) ax = bx.also { bx = ax }
            if (ay > by) ay = by.also { by = ay }
            val e = 2 / v.zoom
            sprite(ax, ay, bx - ax + e, e, -0.95, 1f, 1f, 1f, 0f, unlit = true)
            sprite(ax, by - e, bx - ax + e, e, -0.95, 1f, 1f, 1f, 0f, unlit = true)
            sprite(ax, ay, e, by - ay + e, -0.95, 1f, 1f, 1f, 0f, unlit = true)
            sprite(bx - e, ay, e, by - ay + e, -0.95, 1f, 1f, 1f, 0f, unlit = true)
        }
        if (count == softCount) sprite(0.0, 0.0, 0.001, 0.0, 0.0, 1f, 1f, 1f, 0f)   // an empty mesh is refused
        return publish()
    }

    /** 12.3.0 beta 56: props without a parent are drawn again only when one of them, the fog, the ground or the view changed. */
    private fun stillProps(v: View, halfw: Double, halfh: Double) {
        val now = nowView
        now[0] = v.camx; now[1] = v.camy; now[2] = v.zoom; now[3] = v.vw; now[4] = v.vh; now[5] = v.tile
        now[6] = if (v.iso) 1.0 else 0.0; now[7] = v.cols.toDouble(); now[8] = v.rows.toDouble()
        now[9] = if (v.atlas) 1.0 else 0.0; now[10] = v.sunx; now[11] = v.suny
        if (keptStamp == stillStamp && now.contentEquals(keptView)) {
            putKept()
            return
        }
        val from = count
        val softFrom = softCount
        for (p in props) if (p.parent < 0) drawProp(v, p, halfw, halfh)
        keep(from, softCount - softFrom)
        now.copyInto(keptView)
        keptStamp = stillStamp
    }

    private fun keep(from: Int, soft: Int) {
        val n = count - from
        if (keptDepths.size < n) {
            val room = depths.size
            keptRect = FloatArray(room * 4)
            keptUvs = FloatArray(room * 4)
            keptColors = FloatArray(room * 4)
            keptExtras = FloatArray(room * 4)
            keptDepths = FloatArray(room)
            keptSofts = BooleanArray(room)
        }
        System.arraycopy(rect, from * 4, keptRect, 0, n * 4)
        System.arraycopy(uvs, from * 4, keptUvs, 0, n * 4)
        System.arraycopy(colors, from * 4, keptColors, 0, n * 4)
        System.arraycopy(extras, from * 4, keptExtras, 0, n * 4)
        System.arraycopy(depths, from, keptDepths, 0, n)
        System.arraycopy(softs, from, keptSofts, 0, n)
        keptCount = n
        keptSoft = soft
    }

    private fun putKept() {
        val n = keptCount
        while (count + n > depths.size) grow()
        System.arraycopy(keptRect, 0, rect, count * 4, n * 4)
        System.arraycopy(keptUvs, 0, uvs, count * 4, n * 4)
        System.arraycopy(keptColors, 0, colors, count * 4, n * 4)
        System.arraycopy(keptExtras, 0, extras, count * 4, n * 4)
        System.arraycopy(keptDepths, 0, depths, count, n)
        System.arraycopy(keptSofts, 0, softs, count, n)
        count += n
        softCount += keptSoft
    }

    private fun drawProp(v: View, p: Prop, halfw: Double, halfh: Double) {
        val t = v.tile
        if (!p.alive || p.alpha <= 0f) return
        val px: Double
        val py: Double
        var z: Double
        val lifted: Double
        val hill: Double
        if (p.parent >= 0) {
            val u = walkers.getOrNull(p.parent)
            if (u == null || !u.alive || hidden(u)) return
            lifted = u.lift + p.lift
            hill = groundAt(u.x, u.y)
            px = screenX(v, u.x, u.y) + screenX(v, p.x, p.y)
            py = screenY(v, u.x, u.y) + screenY(v, p.x, p.y) - (if (v.iso) u.size * t * 0.5 else 0.0) - (lifted + hill) * t
            z = depthOf(v, u.x, u.y) - 0.001
        } else {
            if (p.flags and TOP == 0 && fogAt(p.x.toInt(), p.y.toInt()) != 2) return
            lifted = p.lift
            hill = groundAt(p.x, p.y)
            px = screenX(v, p.x, p.y)
            py = screenY(v, p.x, p.y) - (lifted + hill) * t
            z = depthOf(v, p.x, p.y)
        }
        val w = p.w * t
        val h = p.h * t
        val reach = Math.max(w, h)
        if (Math.abs(px - v.camx) >= halfw + reach || Math.abs(py - v.camy) >= halfh + reach) return
        val shadowZ = if (hill > 0.0) z + 0.12 / (if (v.iso) width + height else height) else SHADOW_Z
        z = if (p.flags and TOP != 0) -0.93 else z.coerceIn(-0.9, 0.92)
        if (p.flags and GLYPH != 0) {
            val lo = p.frame.toFloat()
            val hi = p.sheet.toFloat()
            sprite(px - w * 0.5, py - h * 0.5, w, h, z, p.r, p.g, p.b, 5f, lo, hi, lo, hi, p.angle, p.alpha, 1, p.alpha < 1f, false, true)
            return
        }
        val glow = p.flags and GLOW != 0
        val soft = glow || p.flags and SOFT != 0 || p.alpha < 1f
        val pictured = p.frame > 0 && sheetReady(v, p.sheet)
        val kind = if (p.flags and RECT != 0) 0f else if (glow) 4f else 2f
        if (p.flags and SHADOW != 0) {
            val far = t * (0.1 + lifted)
            val sx = px + v.sunx * far
            val sy = py + lifted * t + v.suny * far
            if (pictured) picture(v, sx, sy, w, h, shadowZ, p.frame, p.sheet, p.flags and FLIP != 0, 0f, 0f, 0f, p.angle, 0.38f * p.alpha, true)
            else sprite(sx - w * 0.5, sy - h * 0.5, w, h, shadowZ, 0f, 0f, 0f, kind, angle = p.angle, alpha = 0.38f * p.alpha, soft = true)
        }
        if (pictured) {
            picture(v, px, py, w, h, z, p.frame, p.sheet, p.flags and FLIP != 0, p.r, p.g, p.b, p.angle, p.alpha, soft, glow)
        } else {
            sprite(px - w * 0.5, py - h * 0.5, w, h, z, p.r, p.g, p.b, kind, angle = p.angle, alpha = p.alpha, soft = soft, add = glow, unlit = glow)
        }
    }

    /** Dark tiles over what is not in sight: black where never seen, half dark where seen before. */
    private fun drawFog(v: View) {
        val t = v.tile
        val halfw = v.vw * 0.5 / v.zoom + t * 2
        val halfh = v.vh * 0.5 / v.zoom + t * 2
        var minX = width.toDouble(); var minY = height.toDouble(); var maxX = 0.0; var maxY = 0.0
        for (c in 0 until 4) {
            val px = v.camx + if (c % 2 == 0) -halfw else halfw
            val py = v.camy + if (c / 2 == 0) -halfh else halfh
            val tx = if (v.iso) (px / t + py * 2 / t) * 0.5 else px / t
            val ty = if (v.iso) (py * 2 / t - px / t) * 0.5 else py / t
            minX = minOf(minX, tx); maxX = maxOf(maxX, tx); minY = minOf(minY, ty); maxY = maxOf(maxY, ty)
        }
        val x0 = maxOf(0, minX.toInt())
        val x1 = minOf(width - 1, maxX.toInt() + 3)
        for (cy in maxOf(0, minY.toInt())..minOf(height - 1, maxY.toInt() + 3)) {
            var cx = x0
            while (cx <= x1) {
                val state = fog[cy * width + cx].toInt()
                if (state == 2) { cx++; continue }
                val soft = state == 1
                val alpha = if (soft) 0.5f else 1f
                val up = groundAt(cx + 0.5, cy + 0.5) * t
                var end = cx + 1
                if (v.iso) {
                    val px = screenX(v, cx + 0.5, cy + 0.5)
                    val py = screenY(v, cx + 0.5, cy + 0.5) - up
                    val pad = if (soft) 0.0 else 1.0
                    if (Math.abs(px - v.camx) < halfw + t && Math.abs(py - v.camy) < halfh + t) {
                        sprite(px - t - pad, py - t * 0.5 - pad * 0.5, t * 2 + pad * 2, t + pad, -0.92, 0f, 0f, 0f, 6f, alpha = alpha, soft = soft, unlit = true)
                    }
                } else {
                    while (raised == 0 && end <= x1 && fog[cy * width + end].toInt() == state) end++
                    sprite(cx * t, cy * t - up, (end - cx) * t, t, -0.92, 0f, 0f, 0f, 0f, alpha = alpha, soft = soft, unlit = true)
                }
                cx = end
            }
        }
    }

    /** A small top-down map in a corner of the screen: ground, units and where the camera is. */
    private fun drawMini(v: View) {
        val k = miniSize / maxOf(width, height)
        val mw = width * k
        val mh = height * k
        fun box(x: Double, y: Double, w: Double, h: Double, z: Double, r: Float, g: Float, b: Float) = sprite(
            (x - v.vw * 0.5) / v.zoom + v.camx, (y - v.vh * 0.5) / v.zoom + v.camy, w / v.zoom, h / v.zoom, z, r, g, b, 0f, unlit = true,
        )
        fun channel(c: Int, shift: Int) = ((c shr shift) and 255) / 255f
        fun paint(x: Double, y: Double, w: Double, h: Double, z: Double, c: Int) = box(x, y, w, h, z, channel(c, 16), channel(c, 8), channel(c, 0))
        fun shade(i: Int, j: Int): Int {
            val c = mini[j * miniN + i]
            return when (fogAt((i * 2 + 1) * width / (miniN * 2), (j * 2 + 1) * height / (miniN * 2))) {
                0 -> 0
                1 -> (c shr 1) and 0x7F7F7F
                else -> c
            }
        }
        box(miniX - 2, miniY - 2, mw + 4, mh + 4, -0.96, 0.05f, 0.05f, 0.07f)
        for (j in 0 until miniN) {
            var i = 0
            while (i < miniN) {
                val c = shade(i, j)
                var end = i + 1
                while (end < miniN && shade(end, j) == c) end++
                paint(miniX + i * mw / miniN, miniY + j * mh / miniN, (end - i) * mw / miniN, mh / miniN, -0.962, c)
                i = end
            }
        }
        for (u in walkers) {
            if (!u.alive || hidden(u)) continue
            box(miniX + u.x * k - 1.5, miniY + u.y * k - 1.5, 3.0, 3.0, -0.964, u.r, u.g, u.b)
        }
        val t = v.tile
        val cx = if (v.iso) (v.camx / t + v.camy * 2 / t) * 0.5 else v.camx / t
        val cy = if (v.iso) (v.camy * 2 / t - v.camx / t) * 0.5 else v.camy / t
        val hw = v.vw * 0.5 / v.zoom / t
        val hh = v.vh * 0.5 / v.zoom / t
        val ax = miniX + (cx - hw).coerceIn(0.0, width.toDouble()) * k
        val bx = miniX + (cx + hw).coerceIn(0.0, width.toDouble()) * k
        val ay = miniY + (cy - hh).coerceIn(0.0, height.toDouble()) * k
        val by = miniY + (cy + hh).coerceIn(0.0, height.toDouble()) * k
        box(ax, ay, bx - ax + 1, 1.0, -0.966, 1f, 1f, 1f)
        box(ax, by, bx - ax + 1, 1.0, -0.966, 1f, 1f, 1f)
        box(ax, ay, 1.0, by - ay + 1, -0.966, 1f, 1f, 1f)
        box(bx, ay, 1.0, by - ay + 1, -0.966, 1f, 1f, 1f)
    }

    private fun bufferFor(into: Array<Sprites?>, used: Int): Sprites {
        val room = (used + BLOCK - 1) / BLOCK * BLOCK
        var out = into[turn]
        if (out == null || out.z.size != room) {
            out = Sprites(FloatArray(room * 4), FloatArray(room * 4), FloatArray(room * 4), FloatArray(room), FloatArray(room * 4))
            into[turn] = out
        }
        out.count = used
        return out
    }

    private fun copy(from: Int, out: Sprites, to: Int) {
        System.arraycopy(rect, from * 4, out.rect, to * 4, 4)
        System.arraycopy(uvs, from * 4, out.uv, to * 4, 4)
        System.arraycopy(colors, from * 4, out.color, to * 4, 4)
        System.arraycopy(extras, from * 4, out.extra, to * 4, 4)
        out.z[to] = depths[from]
    }

    /** The solid sprites of this frame. [publishSoft] must follow for the see-through ones, before the next frame. */
    private fun publish(): Sprites {
        val out = bufferFor(pool, count - softCount)
        if (softCount == 0) {
            System.arraycopy(rect, 0, out.rect, 0, count * 4)
            System.arraycopy(uvs, 0, out.uv, 0, count * 4)
            System.arraycopy(colors, 0, out.color, 0, count * 4)
            System.arraycopy(extras, 0, out.extra, 0, count * 4)
            System.arraycopy(depths, 0, out.z, 0, count)
            turn = (turn + 1) % POOL
        } else {
            var n = 0
            for (i in 0 until count) if (!softs[i]) copy(i, out, n++)
        }
        return out
    }

    /** The cell to draw: a unit with directional frames takes the one nearest its angle (frame 0 faces right, clockwise). */
    private fun facing(u: Walker): Int =
        if (u.dirs == 0) u.frame else u.frame + Math.floorMod(Math.round(u.angle / (2.0 * Math.PI / u.dirs)).toInt(), u.dirs)

    private fun publishSoft(): Sprites {
        // far to near: a larger z is farther away. The index in the low bits keeps the order of equal depths.
        val keys = LongArray(softCount)
        var n = 0
        for (i in 0 until count) if (softs[i]) keys[n++] = (((1f - depths[i]) * 1_000_000f).toLong() shl 20) or i.toLong()
        keys.sort()
        val out = bufferFor(softPool, softCount)
        for (k in keys.indices) copy((keys[k] and 0xFFFFF).toInt(), out, k)
        turn = (turn + 1) % POOL
        return out
    }

    companion object {
        const val MAX_UNITS = 10_000
        const val MAX_PROPS = 10_000
        const val MAX_SHEETS = 4
        private const val FLIP = 1
        private const val SOFT = 2
        private const val TOP = 4
        private const val RECT = 8
        private const val GLOW = 16
        private const val GLYPH = 32
        private const val SHADOW = 64
        private const val SHADOW_Z = 0.94
        private const val TERRAIN = 14
        private const val FOG = 15
        private const val MINI = 16
        const val STEP = 0.4
        const val ROAD_SPEED = 1.5
        private const val LOOK = 10
        private const val PROP = 11
        private const val PROP_GONE = 12
        private const val SHEET = 13
        const val BLOCK = 256
        const val POOL = 4
        private const val CELL = 1
        private const val UNIT = 2
        private const val REMOVE = 3
        private const val SET = 4
        private const val COLOR = 5
        private const val PATH = 6
        private const val FOLLOW = 7
        private const val FIELD = 8
        private const val ANIM = 9
        private val AROUND_X = intArrayOf(1, -1, 0, 0, 1, 1, -1, -1)
        private val AROUND_Y = intArrayOf(0, 0, 1, -1, 1, -1, 1, -1)
    }
}
