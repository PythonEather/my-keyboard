package com.expressive.keyboard

import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.hypot

/** The baked walkable polygons the 3D scene view draws (set by the Nav page's "Show in 3D"). */
internal object StudioNavOverlay {
    var pluginId by mutableStateOf("")
    var polys by mutableStateOf<FloatArray?>(null)
}

private val NAV_TOOLS = listOf("Move", "Blocked", "Mud", "Water", "Road", "Jump", "Ladder", "Door", "Path", "Erase")

private fun zoneColor(kind: String): Color = when (kind) {
    "mud" -> Color(0xFF9A6A3A); "water" -> Color(0xFF3A8BD8); "road" -> Color(0xFFD8C060); else -> Color(0xFFE05050)
}

private fun areaColor(area: Int): Color = when (area) { 2 -> zoneColor("mud"); 3 -> zoneColor("water"); 4 -> zoneColor("road"); else -> Color(0xFF40C070) }

private fun segDistance(px: Float, pz: Float, a: FloatArray, b: FloatArray): Float {
    val dx = b[0] - a[0]; val dz = b[2] - a[2]
    val len = dx * dx + dz * dz
    val t = if (len < 1e-6f) 0f else (((px - a[0]) * dx + (pz - a[2]) * dz) / len).coerceIn(0f, 1f)
    return hypot(px - a[0] - dx * t, pz - a[2] - dz * t)
}

private fun inside(points: FloatArray, x: Float, z: Float): Boolean {
    var c = false
    val n = points.size / 2
    var j = n - 1
    for (i in 0 until n) {
        val zi = points[i * 2 + 1]; val zj = points[j * 2 + 1]
        if ((zi > z) != (zj > z) && x < (points[j * 2] - points[i * 2]) * (z - zi) / (zj - zi) + points[i * 2]) c = !c
        j = i
    }
    return c
}

/** 12.3.0 beta 43, Studio > Nav: a top-down map of a scene file to draw zones, links and waypoints, and to bake the navmeshes. */
@Composable
internal fun NavDialog(pkg: String, pluginId: String, onChange: (String) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scenes = remember(pkg) { runCatching { PluginPackage.list(pkg).map { it.path }.filter { SceneFile.isScenePath(it) }.sorted() }.getOrDefault(emptyList()) }
    var scene by remember { mutableStateOf(scenes.firstOrNull().orEmpty()) }
    val file = remember(scene) {
        val f = runCatching { NavBake.parse(PluginPackage.read(pkg, NavBake.pathFor(scene))) }.getOrNull() ?: NavBake.NavFile()
        f.scene = scene
        f
    }
    var rev by remember(scene) { mutableIntStateOf(0) }       // any change of the file
    var rolesRev by remember(scene) { mutableIntStateOf(0) }  // a change that moves the geometry
    var dirty by remember(scene) { mutableStateOf(false) }
    var tool by remember { mutableStateOf("Move") }
    var unitName by remember { mutableStateOf("soldier") }
    var twoWay by remember { mutableStateOf(true) }
    var draft by remember(scene) { mutableStateOf(listOf<Float>()) }   // corners of the zone being drawn
    var linkStart by remember(scene) { mutableStateOf<FloatArray?>(null) }
    var lastPoint by remember(scene) { mutableIntStateOf(-1) }
    var busy by remember { mutableStateOf(false) }
    var message by remember(scene) { mutableStateOf("") }
    var zoom by remember(scene) { mutableFloatStateOf(1f) }
    var pan by remember(scene) { mutableStateOf(Offset.Zero) }

    fun readText(p: String): String? = StudioTerrain.text(pluginId, p) ?: runCatching { PluginPackage.bytes(pkg, p)?.toString(Charsets.UTF_8) }.getOrNull()
    fun readBytes(p: String): ByteArray? = runCatching {
        PluginPackage.bytes(pkg, p) ?: PluginPackage.mediaMarks(pkg)[p]?.let { PluginParser.mediaFile(context, pluginId, it)?.readBytes() }
    }.getOrNull()
    fun terrain(p: String): Terrain.Data? = StudioTerrain.working(pluginId, p) { readText(it) }

    val geo by produceState<NavBake.Geometry?>(null, scene, rolesRev, unitName) {
        val roles = LinkedHashMap(file.roles)
        val climb = file.unit(unitName).climb
        value = if (scene.isEmpty()) null else withContext(Dispatchers.Default) {
            runCatching { NavBake.sceneGeometry(scene, roles, climb, ::readText, ::readBytes, ::terrain) }
                .onFailure { message = it.message ?: it.toString() }.getOrNull()
        }
    }
    val objects = remember(scene) {
        runCatching {
            val arr = org.json.JSONObject(readText(scene)!!).optJSONArray("objects")
            (0 until (arr?.length() ?: 0)).mapNotNull { arr!!.optJSONObject(it)?.optString("id")?.takeIf { id -> id.isNotEmpty() } }
        }.getOrDefault(emptyList())
    }
    val data = file.unit(unitName).data
    val polys by produceState(FloatArray(0), scene, unitName, data) {
        value = withContext(Dispatchers.Default) { runCatching { NavBake.polygons(file.unit(unitName)) }.getOrDefault(FloatArray(0)) }
    }
    LaunchedEffect(polys, pluginId) { if (StudioNavOverlay.polys != null && StudioNavOverlay.pluginId == pluginId) StudioNavOverlay.polys = polys }

    fun changed(geometry: Boolean = false) { file.markStale(); dirty = true; rev++; if (geometry) rolesRev++ }
    fun save() {
        if (!dirty || scene.isEmpty()) return
        runCatching {
            val path = NavBake.pathFor(scene)
            val exists = PluginPackage.list(pkg).any { it.path == path }
            onChange(if (exists) PluginPackage.write(pkg, path, file.text()) else PluginPackage.add(pkg, path, file.text()))
            dirty = false
            Toast.makeText(context, "Saved $path. Save the project to keep it.", Toast.LENGTH_SHORT).show()
        }.onFailure { message = it.message ?: it.toString() }
    }
    fun finishZone() {
        if (draft.size >= 6 && file.zones.size < NavBake.MAX_ITEMS) { file.zones.add(NavBake.Zone(if (tool == "Blocked") "block" else tool.lowercase(), draft.toFloatArray())); changed() }
        draft = emptyList()
    }
    fun bake() {
        if (busy || scene.isEmpty()) return
        val snapshot = NavBake.parse(file.text()) ?: return
        busy = true
        message = "Baking…"
        scope.launch {
            val results = withContext(Dispatchers.Default) {
                NavBake.UNITS.map { name ->
                    name to runCatching {
                        val u = snapshot.unit(name)
                        val g = NavBake.sceneGeometry(snapshot.scene, snapshot.roles, u.climb, ::readText, ::readBytes, ::terrain)
                        NavBake.bake(g, snapshot, u)
                    }
                }
            }
            val failed = ArrayList<String>()
            for ((name, r) in results) r.onSuccess { file.units[name] = it }.onFailure { failed.add("$name: ${it.message}") }
            dirty = true
            rev++
            busy = false
            message = if (failed.isEmpty()) "Baked." else failed.joinToString("\n")
            save()
        }
    }
    fun close() { if (busy) return; save(); onClose() }

    Dialog(
        onDismissRequest = { close() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = true, dismissOnClickOutside = false, decorFitsSystemWindows = false)
    ) {
        StudioToolsFrame {
            CompositionLocalProvider(LocalContentColor provides Color.White) {
            @Suppress("UNUSED_VARIABLE") val redraw = rev
            Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    KitChip(selected = false, onClick = { close() }, label = { Text("Back") })
                    KitChip(selected = false, enabled = !busy, onClick = { bake() }, label = { Text(if (busy) "Baking…" else "Bake") })
                    NAV_TOOLS.forEach { t ->
                        KitChip(selected = tool == t, onClick = { tool = t; draft = emptyList(); linkStart = null; lastPoint = -1 }, label = { Text(t) })
                    }
                }
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // ---- the map
                    Box(Modifier.weight(1f).fillMaxHeight().background(Color(0xFF15181E)).clipToBounds()) {
                        val g = geo
                        val b = remember(g) { g?.bounds() ?: floatArrayOf(-5f, -5f, 5f, 5f) }
                        val cx = (b[0] + b[2]) / 2f; val cz = (b[1] + b[3]) / 2f
                        fun fit(w: Float, h: Float) = minOf(w / (b[2] - b[0]).coerceAtLeast(1f), h / (b[3] - b[1]).coerceAtLeast(1f)) * 0.92f * zoom
                        Canvas(
                            Modifier.fillMaxSize()
                                .pointerInput(scene) { detectTransformGestures { _, p, z, _ -> zoom = (zoom * z).coerceIn(0.3f, 20f); pan += p } }
                                .pointerInput(scene, tool, b, twoWay) {
                                    detectTapGestures { tap ->
                                        val s = fit(size.width.toFloat(), size.height.toFloat())
                                        val x = (tap.x - size.width / 2f - pan.x) / s + cx
                                        val z = (tap.y - size.height / 2f - pan.y) / s + cz
                                        val reach = 24.dp.toPx() / s
                                        val at = floatArrayOf(x, geo?.heightAt(x, z) ?: 0f, z)
                                        when (tool) {
                                            "Blocked", "Mud", "Water", "Road" -> { if (draft.size < NavBake.MAX_ZONE_CORNERS * 2) draft = draft + x + z }
                                            "Jump", "Ladder", "Door" -> {
                                                val start = linkStart
                                                if (start == null) linkStart = at
                                                else if (file.links.size < NavBake.MAX_ITEMS) {
                                                    file.links.add(NavBake.Link(tool.lowercase(), start, at, twoWay))
                                                    linkStart = null
                                                    changed()
                                                }
                                            }
                                            "Path" -> {
                                                val hit = file.points.indices.minByOrNull { hypot(file.points[it][0] - x, file.points[it][2] - z) }
                                                    ?.takeIf { hypot(file.points[it][0] - x, file.points[it][2] - z) <= reach }
                                                if (hit != null) {
                                                    if (hit == lastPoint) lastPoint = -1
                                                    else { if (lastPoint >= 0) { file.join(lastPoint, hit); changed() }; lastPoint = hit }
                                                } else if (file.points.size < NavBake.MAX_ITEMS) {
                                                    file.points.add(at)
                                                    if (lastPoint >= 0) file.join(lastPoint, file.points.size - 1)
                                                    lastPoint = file.points.size - 1
                                                    changed()
                                                }
                                            }
                                            "Erase" -> {
                                                val p = file.points.indices.firstOrNull { hypot(file.points[it][0] - x, file.points[it][2] - z) <= reach }
                                                val l = file.links.indexOfFirst { segDistance(x, z, it.from, it.to) <= reach }
                                                val zi = file.zones.indexOfLast { inside(it.points, x, z) }
                                                if (p != null) { file.removePoint(p); lastPoint = -1; changed() }
                                                else if (l >= 0) { file.links.removeAt(l); changed() }
                                                else if (zi >= 0) { file.zones.removeAt(zi); changed() }
                                            }
                                        }
                                        Unit
                                    }
                                }
                        ) {
                            @Suppress("UNUSED_VARIABLE") val again = rev
                            val s = fit(size.width, size.height)
                            fun at(x: Float, z: Float) = Offset((x - cx) * s + size.width / 2f + pan.x, (z - cz) * s + size.height / 2f + pan.y)
                            fun outline(pts: List<Offset>) = Path().apply {
                                pts.forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) }
                                close()
                            }
                            val corner = at(b[0], b[1]); val far = at(b[2], b[3])
                            drawRect(Color(0xFF2A303A), corner, Size(far.x - corner.x, far.y - corner.y))
                            var i = 0
                            while (i + 1 < polys.size) {
                                val n = polys[i].toInt()
                                val area = polys[i + 1].toInt()
                                if (n < 3 || i + 2 + n * 3 > polys.size) break
                                val path = outline((0 until n).map { at(polys[i + 2 + it * 3], polys[i + 4 + it * 3]) })
                                drawPath(path, areaColor(area).copy(alpha = 0.35f))
                                drawPath(path, areaColor(area), style = Stroke(1f))
                                i += 2 + n * 3
                            }
                            if (g != null) {
                                var k = 0
                                while (k + 9 < g.blockers.size) {
                                    drawPath(outline((0 until 4).map { at(g.blockers[k + it * 2], g.blockers[k + it * 2 + 1]) }), Color(0xCC8890A0))
                                    k += 10
                                }
                            }
                            for (z in file.zones) {
                                val path = outline((0 until z.points.size / 2).map { at(z.points[it * 2], z.points[it * 2 + 1]) })
                                drawPath(path, zoneColor(z.kind).copy(alpha = 0.3f))
                                drawPath(path, zoneColor(z.kind), style = Stroke(2.dp.toPx()))
                            }
                            for (l in file.links) {
                                val from = at(l.from[0], l.from[2]); val to = at(l.to[0], l.to[2])
                                drawLine(Color(0xFFE070E0), from, to, strokeWidth = 3.dp.toPx())
                                drawCircle(Color(0xFFE070E0), 5.dp.toPx(), from)
                                drawCircle(Color(0xFFE070E0), if (l.twoWay) 5.dp.toPx() else 2.dp.toPx(), to)
                            }
                            for (j in file.joins) {
                                val p = file.points[j[0]]; val q = file.points[j[1]]
                                drawLine(Color.White, at(p[0], p[2]), at(q[0], q[2]), strokeWidth = 2.dp.toPx())
                            }
                            file.points.forEachIndexed { n, p -> drawCircle(if (n == lastPoint) Color(0xFFF2A33A) else Color.White, 6.dp.toPx(), at(p[0], p[2])) }
                            val dots = (0 until draft.size / 2).map { at(draft[it * 2], draft[it * 2 + 1]) }
                            dots.forEachIndexed { n, o -> drawCircle(Color(0xFFF2A33A), 5.dp.toPx(), o); if (n > 0) drawLine(Color(0xFFF2A33A), dots[n - 1], o, strokeWidth = 2.dp.toPx()) }
                            linkStart?.let { drawCircle(Color(0xFFF2A33A), 8.dp.toPx(), at(it[0], it[2])) }
                        }
                    }
                    // ---- settings and results
                    Column(Modifier.width(210.dp).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val dim = MaterialTheme.colorScheme.onSurfaceVariant
                        if (scenes.isEmpty()) Text("No scene file yet. Open the Scene tab and use Save scene first.", fontSize = 12.sp, color = dim)
                        if (scenes.size > 1) scenes.forEach { p -> KitChip(selected = scene == p, enabled = !busy, onClick = { save(); scene = p }, label = { Text(SceneFile.nameOf(p)) }) }
                        if (tool in listOf("Blocked", "Mud", "Water", "Road")) {
                            Text("Tap 3 to ${NavBake.MAX_ZONE_CORNERS} corners, then Finish.", fontSize = 11.sp, color = dim)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                KitChip(selected = false, enabled = draft.size >= 6, onClick = { finishZone() }, label = { Text("Finish zone") })
                                KitChip(selected = false, onClick = { draft = draft.dropLast(2) }, label = { Text("Undo") })
                            }
                        }
                        if (tool in listOf("Jump", "Ladder", "Door")) {
                            Text("Tap the start, then the end. Both ends must touch walkable ground.", fontSize = 11.sp, color = dim)
                            KitChip(selected = twoWay, onClick = { twoWay = !twoWay }, label = { Text(if (twoWay) "Two way" else "One way") })
                        }
                        if (tool == "Path") Text("Tap to add points. Tap a point to join to it; tap the orange one to stop.", fontSize = 11.sp, color = dim)
                        if (tool == "Erase") Text("Tap a point, a link or a zone.", fontSize = 11.sp, color = dim)
                        if (message.isNotEmpty()) Text(message, fontSize = 12.sp, color = Color(0xFFF2A33A))
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            NavBake.UNITS.forEach { n -> KitChip(selected = unitName == n, onClick = { unitName = n }, label = { Text(n) }) }
                        }
                        val u = file.unit(unitName)
                        Text(
                            if (!u.baked) "Not baked yet." else "${u.polygons} polygons · ${u.ms} ms · ${u.kb} KB" + if (u.stale) "\nChanged since the bake: bake again." else "",
                            fontSize = 12.sp
                        )
                        Text("Moved objects or terrain in the scene? Bake again.", fontSize = 11.sp, color = dim)
                        KitChip(
                            selected = StudioNavOverlay.polys != null && StudioNavOverlay.pluginId == pluginId,
                            onClick = {
                                val on = StudioNavOverlay.polys != null && StudioNavOverlay.pluginId == pluginId
                                StudioNavOverlay.pluginId = pluginId
                                StudioNavOverlay.polys = if (on) null else polys
                            },
                            label = { Text("Show in 3D scene") }
                        )
                        fun set(next: NavBake.Agent, geometry: Boolean = false) { file.units[unitName] = next; changed(geometry) }
                        @Composable
                        fun step(name: String, v: Float, by: Float, lo: Float, hi: Float, apply: (Float) -> Unit) {
                            Text("$name ${"%.2f".format(v)}", fontSize = 12.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                KitChip(selected = false, onClick = { apply((v - by).coerceIn(lo, hi)) }, label = { Text("−") })
                                KitChip(selected = false, onClick = { apply((v + by).coerceIn(lo, hi)) }, label = { Text("+") })
                            }
                        }
                        step("Agent radius", u.radius, 0.1f, 0.1f, 10f) { set(u.copy(radius = it)) }
                        step("Height", u.height, 0.1f, 0.3f, 20f) { set(u.copy(height = it)) }
                        step("Climb", u.climb, 0.1f, 0f, 5f) { set(u.copy(climb = it), true) }
                        step("Slope", u.slope, 5f, 5f, 85f) { set(u.copy(slope = it)) }
                        step("Cell", u.cell, 0.05f, 0.1f, 5f) { set(u.copy(cell = it)) }
                        Text("Path costs (ground is 1)", fontSize = 12.sp, color = dim)
                        step("Mud", file.mud, 0.5f, 0.5f, 20f) { file.mud = it; changed() }
                        step("Water", file.water, 0.5f, 0.5f, 20f) { file.water = it; changed() }
                        step("Road", file.road, 0.1f, 0.1f, 5f) { file.road = it; changed() }
                        Text("Objects: tap to change the role", fontSize = 12.sp, color = dim)
                        // built lazily: a button for each of thousands of objects at once froze the page on large scenes
                        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 240.dp)) {
                            items(objects) { id ->
                                @Suppress("UNUSED_VARIABLE") val again = rev
                                KitChip(
                                    selected = file.role(id) != "auto",
                                    onClick = { file.setRole(id, NavBake.ROLES[(NavBake.ROLES.indexOf(file.role(id)) + 1) % NavBake.ROLES.size]); dirty = true; rev++; rolesRev++ },
                                    label = { Text("$id: ${file.role(id)}") }
                                )
                            }
                        }
                    }
                }
            }
            }
        }
    }
}
