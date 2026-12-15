package com.expressive.keyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/*
 * 12.2.0 beta 16, PocketLight Model editor: the Mesh button of the Studio toolbar opens this editor.
 *
 * The mesh is drawn by the editor itself on a Compose Canvas (no OpenGL): every face is projected on the screen, the ones that look away are
 * left out, and the rest are painted far to near (MeshScene in MeshEdit.kt). A tap picks the nearest face under the finger. One finger
 * drags the view round the mesh, two fingers pinch to zoom.
 *
 * Tools work on the picked faces: Add a shape, Move and Scale with the step buttons (the Step row says how far one tap moves), Extrude,
 * Delete, and Colour. Undo and Redo go back and forth through the changes (picking a face is not a change).
 *
 * 12.2.0 beta 32: Rotate (a degree step), Mirror (a copy across the x, y or z plane), Array (one copy after another) and Parts. A part is a
 * named group of faces with a pivot; the part chips pick a part's faces, new shapes go into the chosen part, and a pivot shows as a small
 * cross. Parts are what a turret, a gun or a wheel turn on once the animation editor comes.
 *
 * 12.2.0 beta 33: Views, handles and a reference picture. The View buttons look at the model from the Front, Back, Left, Right or Top without
 * perspective (or Iso with it); Flat switches the perspective off in any view. One finger drags the view round (Orbit), slides it (Pan) or
 * moves the reference picture (Image); two fingers pinch. The handles on the picked faces (MeshGizmo.kt) move, turn or scale them by a drag,
 * snapping to the Step row, the Turn degrees or 10 %, and one drag is one undo step. The reference picture is a drawing to trace; it shows in the
 * flat views, one place and size for each view, and is not saved with the mesh.
 *
 * 12.2.0 beta 34: Lit. The view can show the model the way the game draws it (MeshLit.kt): the mesh is written as the .glb that Save writes,
 * read by the engine's own model loader and drawn by the engine's scene renderer with a sun, a fill light and ambient light. The picture is
 * drawn on a thread of its own, small, and stretched under the editor's lines, picked faces and handles. Sun keeps the light where it is in
 * the world, so turning the view changes the shading like it does in a game; Camera lights from the side of the eye. Inset (Raised, Sunk,
 * Flat) makes a panel inside each picked face, and Edge lines draw a light line on every sharp edge.
 *
 * 12.2.0 beta 35: the lit view is drawn by the GPU (MeshGl.kt): a TextureView with its own GL thread runs the engine's own scene renderer, with
 * the sun's real shadow; when the GPU view cannot start the CPU picture of beta 34 is shown instead (the GPU button switches it off). The
 * Pick row can pick Faces, Points or Edges; points and edges move by the Step, points weld, and edges bevel (MeshPoints.kt). Bevel cuts the
 * sharp edges of the picked faces; Bake shadow darkens corners and gaps in the face colours. The Animate tab holds the clips (MeshAnim.kt): a
 * timeline with keys for each part (move, turn, scale), play with speed, loop, and the pose of the clip shown in the view. Clips are saved in
 * the mesh file; they are not in the .glb yet.
 *
 * 12.2.0 beta 38: easing for clips, Copy pose, Loop cut, and the rest of the modelling tools. Knife cuts a face between two points or two edges, Bridge
 * joins two faces with a ring of faces, Merge joins points that are close. Modifiers (MeshMods.kt) stay on a part as a list: Mirror, Array, Solidify,
 * Subdivide and Camo (a camouflage picture with UV coordinates). The Lit view and the saved .glb show their result while the faces stay as you
 * made them; Apply makes them real faces. The handles also work on picked points (Pick: Points).
 *
 * Save writes two files into models/: `<name>.mesh.json` (what this editor opens again) and `<name>.glb` (what a game loads). A new model
 * can be put into the scene at once, the way Import model does it. The rules for faces, files and the .glb are in MeshEdit.kt.
 */

private val PALETTE = listOf(
    0x5E8C45, 0x3F5F2F, 0x8A5A32, 0x3A3A3A, 0x1E1E1E, 0xC8B27A,
    0xA0A4A8, 0xE8E8E8, 0xB83A3A, 0x3A6FB8, 0xE0B030, 0xD9772B
)

private val STEPS = listOf(0.05f, 0.1f, 0.25f, 0.5f, 1f)

/** The degrees one tap of a Turn button turns. */
private val ANGLES = listOf(5f, 15f, 45f, 90f)

/** How many pieces an Array makes (the original and its copies). */
private val ARRAY_COUNTS = listOf(2, 3, 4, 8)

/** Scale tools change the size by this factor (and by 1 / this factor to go back). */
private const val SCALE_FACTOR = 1.1f

/** The lengths a clip can be set to with one tap (seconds). */
private val DURATIONS = listOf(0.5f, 1f, 2f, 4f)

/** The speeds of the Play button. */
private val SPEEDS = listOf(0.5f, 1f, 2f)

/** The distances (units) of Merge: points closer than this are joined. */
private val MERGE_DISTANCES = listOf(0.01f, 0.05f, 0.1f, 0.25f)

/** The sizes (units one picture tile covers) of a camo modifier. */
private val CAMO_SIZES = listOf(0.5f, 1f, 1.5f, 3f)

/** More points than this are not all drawn and tapped: only the points of the picked faces are. */
private const val MAX_SHOWN_POINTS = 3000

/** More edges than this are not all drawn and tapped: only the edges of the picked faces are. */
private const val MAX_SHOWN_EDGES = 4000

/** The points a tap can pick: all of them, or the ones of the picked faces when there are many. */
private fun candidatePoints(mesh: EditMesh, sel: Set<Int>): IntArray {
    if (mesh.vertexCount <= MAX_SHOWN_POINTS) return IntArray(mesh.vertexCount) { it }
    val seen = java.util.TreeSet<Int>()
    for (f in sel) if (f in mesh.faces.indices) for (v in mesh.faces[f].ids) seen.add(v)
    return seen.toIntArray()
}

/** The edges (see MeshPoints.edgeKey) a tap can pick: all of them, or the ones of the picked faces when there are many. */
private fun candidateEdges(mesh: EditMesh, sel: Set<Int>): LongArray {
    fun collect(faces: Iterable<Int>): LongArray {
        val seen = LinkedHashSet<Long>()
        for (f in faces) {
            if (f !in mesh.faces.indices) continue
            val ids = mesh.faces[f].ids
            for (k in ids.indices) seen.add(MeshPoints.edgeKey(ids[k], ids[(k + 1) % ids.size]))
        }
        return seen.toLongArray()
    }
    val all = collect(mesh.faces.indices)
    return if (all.size <= MAX_SHOWN_EDGES) all else collect(sel)
}

/** The point of [pts] that is nearest to the screen place (x, y), within [maxPx] pixels, or -1. */
private fun nearestPoint(mesh: EditMesh, view: MeshView, pts: IntArray, x: Float, y: Float, maxPx: Float): Int {
    val t = FloatArray(3)
    var best = -1
    var bd = maxPx * maxPx
    for (v in pts) {
        if (!view.project(mesh.pos[v * 3], mesh.pos[v * 3 + 1], mesh.pos[v * 3 + 2], t)) continue
        val dx = t[0] - x
        val dy = t[1] - y
        val d = dx * dx + dy * dy
        if (d < bd) { bd = d; best = v }
    }
    return best
}

/** The edge of [edges] whose line on the screen is nearest to (x, y), within [maxPx] pixels, or -1. */
private fun nearestEdge(mesh: EditMesh, view: MeshView, edges: LongArray, x: Float, y: Float, maxPx: Float): Long {
    val a = FloatArray(3)
    val b = FloatArray(3)
    var best = -1L
    var bd = maxPx * maxPx
    for (e in edges) {
        val p = MeshPoints.edgeA(e)
        val q = MeshPoints.edgeB(e)
        if (!view.project(mesh.pos[p * 3], mesh.pos[p * 3 + 1], mesh.pos[p * 3 + 2], a)) continue
        if (!view.project(mesh.pos[q * 3], mesh.pos[q * 3 + 1], mesh.pos[q * 3 + 2], b)) continue
        val ex = b[0] - a[0]
        val ey = b[1] - a[1]
        val len2 = ex * ex + ey * ey
        val k = if (len2 < 1e-6f) 0f else (((x - a[0]) * ex + (y - a[1]) * ey) / len2).coerceIn(0f, 1f)
        val dx = a[0] + ex * k - x
        val dy = a[1] + ey * k - y
        val d = dx * dx + dy * dy
        if (d < bd) { bd = d; best = e }
    }
    return best
}

/** A reference picture is shown this many units wide until it is resized. */
private const val REF_WIDTH = 4f

/** A picture is cut down to about this many pixels on its longest side when it is opened. */
private const val REF_MAX_PX = 1600

private val AXIS_COLORS = listOf(Color(0xFFE05050), Color(0xFF50C060), Color(0xFF5080E0))

private val GIZMO_ACTIVE = Color(0xFFFFC107)

private fun viewTitle(name: String): String = when (name) {
    "front" -> uiL("Front", "Спереди")
    "back" -> uiL("Back", "Сзади")
    "left" -> uiL("Left", "Слева")
    "right" -> uiL("Right", "Справа")
    "top" -> uiL("Top", "Сверху")
    else -> uiL("Iso", "Изо")
}

/** The picture at [uri] as an image to draw, cut down to REF_MAX_PX; null when it cannot be read. */
private fun decodeReference(ctx: Context, uri: Uri): ImageBitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / sample > REF_MAX_PX) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }?.asImageBitmap()
}.getOrNull()

@Composable
private fun MeshBtn(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, selected: Boolean = false, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier.height(34.dp).clip(RoundedCornerShape(4.dp))
            .background(if (selected) cs.primary else cs.surfaceVariant)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text, fontSize = 12.sp, maxLines = 1,
            color = if (selected) cs.onPrimary else if (enabled) cs.onSurface else cs.onSurface.copy(alpha = 0.38f)
        )
    }
}

@Composable
private fun MeshLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun MeshEditorDialog(pkg: String, pluginId: String, onSaved: (stored: String, glbPath: String) -> Unit, onClose: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val history = remember { MeshHistory() }
    var current by remember { mutableStateOf(pkg) }
    var state by remember { mutableStateOf(MeshState.EMPTY) }
    var cam by remember { mutableStateOf(MeshCam()) }
    var step by remember { mutableFloatStateOf(0.25f) }
    var multi by remember { mutableStateOf(false) }
    var color by remember { mutableIntStateOf(PALETTE[0]) }
    var name by remember { mutableStateOf("") }
    var dirty by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var openMenu by remember { mutableStateOf(false) }
    var confirmClose by remember { mutableStateOf(false) }
    var angle by remember { mutableFloatStateOf(15f) }
    var arrayCount by remember { mutableIntStateOf(4) }
    var activePart by remember { mutableIntStateOf(0) }
    var namingPart by remember { mutableStateOf(false) }
    var parentMenu by remember { mutableStateOf(false) }
    var viewName by remember { mutableStateOf("free") }
    var dragMode by remember { mutableIntStateOf(0) } // 0 orbit, 1 pan, 2 reference picture
    var gizmoMode by remember { mutableIntStateOf(MeshGizmo.MOVE) }
    var gizmoHandle by remember { mutableIntStateOf(-1) }
    var snap by remember { mutableStateOf(true) }
    var edgeLines by remember { mutableStateOf(true) }
    var lit by remember { mutableStateOf(true) }
    var sunLight by remember { mutableStateOf(true) }
    var litPic by remember { mutableStateOf<ImageBitmap?>(null) }
    var litNote by remember { mutableStateOf<String?>(null) }
    var viewPx by remember { mutableStateOf(IntSize.Zero) }
    // 12.2.0 beta 35: the GPU view, what a tap picks, the baked shadow, and the animation clips
    var gpu by remember { mutableStateOf(true) }
    var gpuShadow by remember { mutableStateOf(true) }
    var gpuProblem by remember { mutableStateOf<String?>(null) }
    var gpuHost by remember { mutableStateOf<MeshGlHost?>(null) }
    var gpuReady by remember { mutableStateOf(false) }
    var pickMode by remember { mutableIntStateOf(0) } // 0 faces, 1 points, 2 edges
    var ptSel by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var edgeSel by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var poseCopy by remember { mutableStateOf<FloatArray?>(null) }
    var modAxis by remember { mutableIntStateOf(0) }
    var mergeDist by remember { mutableFloatStateOf(0.05f) }
    var camoSize by remember { mutableFloatStateOf(1.5f) }
    var camoSeed by remember { mutableIntStateOf(1) }
    var shadowStrength by remember { mutableFloatStateOf(1f) }
    var busy by remember { mutableStateOf(false) }
    var tab by remember { mutableIntStateOf(0) } // 0 model, 1 animate
    var clips by remember { mutableStateOf<List<MeshClip>>(emptyList()) }
    var clipIdx by remember { mutableIntStateOf(0) }
    var animTime by remember { mutableFloatStateOf(0f) }
    var playing by remember { mutableStateOf(false) }
    var playSpeed by remember { mutableFloatStateOf(1f) }
    var namingClip by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val litCache = remember { MeshLit.Cache() }
    val litThread = remember { Executors.newSingleThreadExecutor { r -> Thread(r, "mesh-lit").also { it.isDaemon = true } } }
    DisposableEffect(Unit) { onDispose { litThread.shutdownNow() } }
    val litDispatcher = remember { litThread.asCoroutineDispatcher() }
    // the lit picture is made again when the mesh, the camera, the size of the view or the light changes; a newer change drops an older one
    // that has not started (one thread, and a cancelled job never runs)
    // the mesh as it is shown: in the Animate tab it stands in the pose the clip has at the time (twenty poses a second at the most)
    val gpuShown = lit && gpu && gpuProblem == null
    val animClip = if (tab == 1) clips.getOrNull(clipIdx) else null
    val shownTime = (animTime * 20f).roundToInt() / 20f
    val shown = remember(state.mesh, animClip, shownTime) { if (animClip != null) MeshAnim.pose(state.mesh, animClip, shownTime) else state.mesh }
    // 12.2.0 beta 38: the Lit view draws the mesh with the modifiers of its parts applied (then the pose of the clip); picking and the lines stay on the plain faces
    val bakedBase = remember(state.mesh) { try { MeshMods.bake(state.mesh) } catch (e: IllegalArgumentException) { state.mesh } }
    val litMesh = remember(bakedBase, animClip, shownTime) { if (animClip != null) MeshAnim.pose(bakedBase, animClip, shownTime) else bakedBase }
    LaunchedEffect(litMesh, cam, viewPx, lit, sunLight, gpuShown) {
        if (!lit || gpuShown || viewPx.width < 8 || viewPx.height < 8) return@LaunchedEffect
        val sz = MeshLit.sizeFor(viewPx.width, viewPx.height)
        val meshNow = litMesh
        val camNow = cam
        val light = if (sunLight) MeshLit.SUN else MeshLit.CAMERA
        val made = withContext(litDispatcher) {
            val pic = MeshLit.render(litCache, meshNow, camNow, sz[0], sz[1], light) ?: return@withContext null
            Bitmap.createBitmap(pic.pixels, pic.w, pic.h, Bitmap.Config.ARGB_8888).asImageBitmap()
        }
        litPic = made
        litNote = if (made == null && !meshNow.isEmpty()) litCache.problem else null
    }
    // the GPU view must draw a frame soon after it starts, else the CPU picture takes over
    LaunchedEffect(gpuShown) {
        gpuReady = false
        if (!gpuShown) { gpuHost = null; return@LaunchedEffect }
        var waited = 0
        while (waited < 50) {
            val h = gpuHost
            if (h != null && (h.frames > 0 || h.problem != null)) break
            delay(100)
            waited++
        }
        val h = gpuHost
        if (h != null && h.frames > 0 && h.problem == null) gpuReady = true
        else if (gpuProblem == null) gpuProblem = h?.problem ?: uiL("it drew no picture in time", "он не нарисовал кадр вовремя")
    }
    // Play: the time runs on with the screen's frames
    LaunchedEffect(playing, clipIdx, tab) {
        if (!playing || tab != 1) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val dt = (now - last) / 1_000_000_000f
            last = now
            val c = clips.getOrNull(clipIdx) ?: break
            val next = animTime + dt * playSpeed
            if (!c.loop && next >= c.duration) { animTime = c.duration; playing = false; break }
            animTime = MeshAnim.wrap(c, next)
        }
    }
    var refImage by remember { mutableStateOf<ImageBitmap?>(null) }
    var refName by remember { mutableStateOf("") }
    var refAlpha by remember { mutableFloatStateOf(0.5f) }
    val refPlace = remember { mutableStateMapOf<String, FloatArray>() } // view name -> [right, up, width] in units
    val ctx = LocalContext.current

    fun requestClose() { if (dirty && !state.mesh.isEmpty()) confirmClose = true else onClose() }

    fun frame() {
        val f = MeshScene.frame(state.mesh, state.sel)
        cam = cam.copy(tx = f[0], ty = f[1], tz = f[2], dist = (f[3] * 2.2f).coerceIn(1.5f, 60f))
    }

    /** One change of the mesh. [f] may refuse with a message (a mesh that would be too big). */
    fun change(keepPicks: Boolean = false, f: (MeshState) -> MeshState) {
        val before = state
        val after = try { f(before) } catch (e: IllegalArgumentException) { message = e.message; return }
        if (after === before) return
        history.push(before)
        state = after
        dirty = true
        message = null
        // the picked points and edges are numbers of points: only a change that keeps the numbering keeps them
        if (!keepPicks) { ptSel = emptySet(); edgeSel = emptySet() }
    }

    /** Bevels [keys] (edges) by the Step and says what was done. */
    fun bevelEdges(keys: List<Long>) {
        if (keys.isEmpty()) { message = uiL("There is no edge to bevel.", "Нет рёбер для фаски."); return }
        val r = try { MeshPoints.bevel(state.mesh, keys, step) } catch (e: IllegalArgumentException) { message = e.message; return }
        if (r.done == 0) { message = uiL("No edge could be bevelled: ${r.note}.", "Ни одно ребро не удалось скосить: ${r.note}."); return }
        change { MeshState(r.mesh, emptySet()) }
        message = uiL(
            "${r.done} edges bevelled" + (if (r.skipped > 0) ", ${r.skipped} left as they were (${r.note})" else "") + ".",
            "Скошено рёбер: ${r.done}" + (if (r.skipped > 0) ", оставлено: ${r.skipped} (${r.note})" else "") + "."
        )
    }

    /** Bakes the shadow into the colours on a thread of its own (a big mesh takes a moment). */
    fun bake() {
        if (state.mesh.isEmpty() || busy) return
        val before = state
        val strength = shadowStrength
        busy = true
        message = uiL("Baking the shadow...", "Запекаю тень...")
        scope.launch {
            val made = withContext(Dispatchers.Default) { try { MeshPoints.bakeShadow(before.mesh, before.sel, strength) } catch (e: IllegalArgumentException) { null } }
            busy = false
            if (made == null) { message = uiL("The shadow could not be baked.", "Не удалось запечь тень."); return@launch }
            if (state !== before) { message = uiL("The mesh changed meanwhile. Bake again.", "Сетка изменилась. Запеките снова."); return@launch }
            if (made === before.mesh) { message = uiL("Nothing here to darken.", "Здесь нечего затемнять."); return@launch }
            change { MeshState(made, it.sel) }
            message = uiL("Shadow baked into the colours. Undo takes it back.", "Тень запечена в цвета. Отмена вернёт всё назад.")
        }
    }

    /** 12.2.0 beta 38: cuts the faces across the one picked edge. */
    fun loopCut(key: Long) {
        val r = try { MeshLoop.cut(state.mesh, MeshPoints.edgeA(key), MeshPoints.edgeB(key)) } catch (e: IllegalArgumentException) { message = e.message; return }
        change { MeshState(r.mesh, r.picked) }
        message = uiL("Cut through ${r.cut} faces.", "Разрезано граней: ${r.cut}.")
    }

    /** 12.2.0 beta 38: one of the cutting tools (MeshCut); the faces it made are picked and the note says what was done. */
    fun cutTool(f: (EditMesh) -> MeshCut.Result) {
        val r = try { f(state.mesh) } catch (e: IllegalArgumentException) { message = e.message; return }
        change { MeshState(r.mesh, r.picked) }
        message = r.note + "."
        ScriptHost.log(pluginId, "mesh: ${r.note}")
    }

    /** Puts [mod] on the end of the modifiers of the chosen part. */
    fun addMod(mod: MeshMod) {
        val ap = activePart.coerceIn(0, state.mesh.parts.size - 1)
        change(true) { MeshMods.add(it, ap, mod) }
        if (message == null) {
            message = uiL("${mod.label()} is on ${state.mesh.parts[ap].name}. The Lit view shows it.", "${mod.label()} на детали ${state.mesh.parts[ap].name}. Смотрите в режиме Lit.")
            ScriptHost.log(pluginId, "mesh: modifier ${mod.label()} on part ${state.mesh.parts[ap].name}")
        }
    }

    /** Sets the pose of the chosen part at the current time: [f] changes the nine numbers (move x y z, turn x y z, scale x y z). */
    fun editPose(f: (FloatArray) -> Unit) {
        val c = clips.getOrNull(clipIdx) ?: return
        val part = state.mesh.parts[activePart.coerceIn(0, state.mesh.parts.size - 1)].name
        val v = MeshAnim.sample(c.trackOf(part), animTime).copyOf()
        f(v)
        try {
            val made = MeshAnim.setKey(c, part, animTime, v)
            clips = clips.mapIndexed { k, x -> if (k == clipIdx) made else x }
            dirty = true
            message = null
        } catch (e: IllegalArgumentException) {
            message = e.message
        }
    }

    fun setClip(c: MeshClip) {
        clips = clips.mapIndexed { k, x -> if (k == clipIdx) c else x }
        animTime = animTime.coerceIn(0f, c.duration)
        dirty = true
    }

    fun pickOnly(sel: Set<Int>) { state = MeshState(state.mesh, sel) }

    fun setView(p: MeshViews.Preset) {
        viewName = p.name
        cam = cam.copy(yaw = p.yaw, pitch = p.pitch, ortho = p.ortho)
    }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            val img = decodeReference(ctx, uri)
            if (img == null) {
                message = uiL("That picture cannot be opened.", "Не удалось открыть картинку.")
            } else {
                refImage = img
                refName = (uri.lastPathSegment ?: "picture").substringAfterLast('/') + " (${img.width} x ${img.height})"
                message = null
                if (MeshViews.find(viewName)?.ortho != true) MeshViews.find("front")?.let { setView(it) }
            }
        }
    }

    /** A new shape; the view moves to it only when it is the first one (later it would jump away from what you are building). */
    fun addShape(kind: String) {
        val wasEmpty = state.mesh.isEmpty()
        change { MeshOps.add(it, MeshPrims.build(kind, color), activePart.coerceIn(0, it.mesh.parts.size - 1)) }
        if (wasEmpty) frame()
    }

    fun openFile(path: String) {
        val text = runCatching { PluginPackage.read(current, path) }.getOrNull()
        if (text == null) { message = uiL("$path cannot be read here.", "$path нельзя прочитать здесь."); return }
        val mesh = try { MeshJson.read(text) } catch (e: IllegalArgumentException) {
            message = "$path: ${e.message}"
            ScriptHost.log(pluginId, "mesh: $path could not be opened (${e.message})")
            return
        }
        history.push(state)
        state = MeshState(mesh, emptySet())
        name = path.removePrefix("models/").removeSuffix(MeshJson.SUFFIX)
        dirty = false
        message = null
        ptSel = emptySet(); edgeSel = emptySet()
        clips = try { MeshAnim.readClips(text) } catch (e: IllegalArgumentException) {
            message = uiL("The clips of $path could not be read (${e.message}).", "Клипы $path не прочитаны (${e.message}).")
            emptyList()
        }
        clipIdx = 0; animTime = 0f; playing = false
        frame()
        ScriptHost.log(pluginId, "mesh: opened $path (${mesh.faces.size} faces, ${mesh.triangleCount} triangles)")
    }

    fun save(rawName: String, addToScene: Boolean) {
        val mesh = state.mesh
        if (mesh.isEmpty()) { message = uiL("Nothing to save: the mesh has no faces.", "Нечего сохранять: в сетке нет граней."); return }
        val stem = MeshJson.safeStem(rawName)
        val srcPath = "models/$stem${MeshJson.SUFFIX}"
        val glbPath = "models/$stem.glb"
        val paths = PluginPackage.list(current).map { it.path }.toSet()
        if (glbPath in paths && srcPath !in paths) {
            message = uiL("$glbPath is already in the project and was not made by this editor. Pick another name.", "$glbPath уже есть в проекте и сделан не этим редактором. Выберите другое имя.")
            ScriptHost.log(pluginId, "mesh: not saved, $glbPath is not one of ours")
            return
        }
        try {
            val glb = MeshGlb.write(mesh, stem, clips)
            var s = PluginPackage.putBytes(current, srcPath, MeshJson.write(mesh, stem, clips).toByteArray(Charsets.UTF_8), replace = true)
            s = PluginPackage.putBytes(s, glbPath, glb, replace = true)
            val isNew = glbPath !in paths
            current = s
            name = stem
            dirty = false
            // the Studio's scene shows the new file at once, and a model that was not there before goes into the scene (as Import model does)
            GlTextureFiles.registerBytes(pluginId, glbPath, glb)
            if (isNew && addToScene) StudioAddModels.request(pluginId, listOf(glbPath))
            message = uiL("Saved $glbPath.", "Сохранено: $glbPath.")
            ScriptHost.log(pluginId, "mesh: saved $glbPath (${mesh.faces.size} faces, ${mesh.triangleCount} triangles, ${ModelReport.sizeText(glb.size)}) and $srcPath")
            onSaved(s, glbPath)
        } catch (e: IllegalArgumentException) {
            message = e.message
            ScriptHost.log(pluginId, "mesh: not saved (${e.message})")
        }
    }

    Dialog(
        onDismissRequest = { requestClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = true, dismissOnClickOutside = false, decorFitsSystemWindows = false)
    ) {
        Surface(Modifier.fillMaxSize(), color = cs.surface) {
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                // ---- top bar
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp).horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(onClick = { requestClose() }) { Icon(Icons.Rounded.Close, uiL("Close", "Закрыть")) }
                    Text(
                        uiL("Mesh editor", "Редактор сетки") + (if (name.isNotEmpty()) " · $name" else "") + (if (dirty) " *" else ""),
                        style = MaterialTheme.typography.titleSmall, maxLines = 1
                    )
                    Spacer(Modifier.width(6.dp))
                    MeshBtn(uiL("New", "Новая"), Modifier.width(56.dp)) {
                        history.push(state)
                        state = MeshState.EMPTY
                        name = ""
                        dirty = false
                        message = null
                        cam = MeshCam()
                        ptSel = emptySet(); edgeSel = emptySet()
                        clips = emptyList(); clipIdx = 0; animTime = 0f; playing = false
                    }
                    Box {
                        MeshBtn(uiL("Open", "Открыть"), Modifier.width(60.dp)) { openMenu = true }
                        DropdownMenu(expanded = openMenu, onDismissRequest = { openMenu = false }) {
                            val files = PluginPackage.list(current).map { it.path }.filter { MeshJson.isMeshPath(it) }
                            if (files.isEmpty()) {
                                DropdownMenuItem(text = { Text(uiL("No saved meshes yet", "Сохранённых сеток пока нет")) }, enabled = false, onClick = {})
                            } else {
                                for (p in files) DropdownMenuItem(text = { Text(p.removePrefix("models/")) }, onClick = { openMenu = false; openFile(p) })
                            }
                        }
                    }
                    MeshBtn(uiL("Undo", "Отменить"), Modifier.width(66.dp), enabled = history.canUndo) {
                        history.undo(state)?.let { state = it; dirty = true; message = null; ptSel = emptySet(); edgeSel = emptySet() }
                    }
                    MeshBtn(uiL("Redo", "Повторить"), Modifier.width(74.dp), enabled = history.canRedo) {
                        history.redo(state)?.let { state = it; dirty = true; message = null; ptSel = emptySet(); edgeSel = emptySet() }
                    }
                    MeshBtn(uiL("Frame", "Показать"), Modifier.width(66.dp)) { frame() }
                    MeshBtn(uiL("Save", "Сохранить"), Modifier.width(80.dp), enabled = !state.mesh.isEmpty(), selected = dirty) { saving = true }
                }

                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                    val wide = maxWidth > maxHeight

                    val viewport: @Composable (Modifier) -> Unit = { mod ->
                        Box(mod.background(Color(0xFF262A31))) {
                            val creaseMap = remember(state.mesh, edgeLines, tab) { if (edgeLines && tab == 0) MeshLook.creases(state.mesh) else null }
                            val gridColor = Color(0x33FFFFFF)
                            // the bottom layer: the reference picture, the floor grid and the axes (the GPU picture lies over it)
                            Canvas(Modifier.fillMaxSize()) {
                                val view = MeshView(cam, size.width, size.height)
                                val tmp = FloatArray(3)
                                val tmp2 = FloatArray(3)
                                fun line(x1: Float, y1: Float, z1: Float, x2: Float, y2: Float, z2: Float, c: Color, w: Float) {
                                    if (view.project(x1, y1, z1, tmp) && view.project(x2, y2, z2, tmp2)) drawLine(c, Offset(tmp[0], tmp[1]), Offset(tmp2[0], tmp2[1]), strokeWidth = w)
                                }
                                // the reference picture, under everything: in a flat view it sits where the user put it
                                val ref = refImage
                                if (ref != null && cam.ortho && MeshViews.find(viewName)?.ortho == true) {
                                    val pl = refPlace[viewName] ?: floatArrayOf(0f, 0f, REF_WIDTH)
                                    val wx = view.right[0] * pl[0] + view.up[0] * pl[1]
                                    val wy = view.up[1] * pl[1]
                                    val wz = view.right[2] * pl[0] + view.up[2] * pl[1]
                                    if (view.project(wx, wy, wz, tmp)) {
                                        val wpx = pl[2] / view.unitsPerPixel(cam.dist)
                                        val hpx = wpx * ref.height / ref.width
                                        drawImage(
                                            image = ref,
                                            dstOffset = IntOffset((tmp[0] - wpx / 2f).roundToInt(), (tmp[1] - hpx / 2f).roundToInt()),
                                            dstSize = IntSize(max(1, wpx.roundToInt()), max(1, hpx.roundToInt())),
                                            alpha = refAlpha
                                        )
                                    }
                                }
                                // the floor: a grid of 1 unit, and the three axes
                                for (i in -4..4) {
                                    line(i.toFloat(), 0f, -4f, i.toFloat(), 0f, 4f, gridColor, 1f)
                                    line(-4f, 0f, i.toFloat(), 4f, 0f, i.toFloat(), gridColor, 1f)
                                }
                                line(0f, 0f, 0f, 1.5f, 0f, 0f, Color(0xFFE05050), 2f)
                                line(0f, 0f, 0f, 0f, 1.5f, 0f, Color(0xFF50C060), 2f)
                                line(0f, 0f, 0f, 0f, 0f, 1.5f, Color(0xFF5080E0), 2f)
                            }
                            if (gpuShown) {
                                MeshGlLayer(
                                    Modifier.fillMaxSize(), litMesh, cam, if (sunLight) MeshLit.SUN else MeshLit.CAMERA, gpuShadow,
                                    onHost = { gpuHost = it }, onProblem = { gpuProblem = it }
                                )
                            }
                            Canvas(
                                Modifier.fillMaxSize()
                                    .onSizeChanged { viewPx = it }
                                    // the handles come first, in the Initial pass: a finger that lands on a handle is theirs, and the view gestures below see it consumed
                                    .pointerInput(Unit) {
                                        awaitEachGesture {
                                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                            val mode = gizmoMode
                                            val onPoints = pickMode == 1
                                            if (mode == MeshGizmo.OFF || tab != 0 || pickMode == 2 || (onPoints && ptSel.isEmpty()) || (!onPoints && state.sel.isEmpty())) return@awaitEachGesture
                                            val c = (if (onPoints) MeshGizmo.centerOfPoints(state.mesh, ptSel) else MeshGizmo.center(state.mesh, state.sel)) ?: return@awaitEachGesture
                                            val lay = MeshGizmo.layout(mode, c, MeshView(cam, size.width.toFloat(), size.height.toFloat())) ?: return@awaitEachGesture
                                            val h = MeshGizmo.hit(lay, down.position.x, down.position.y, 28.dp.toPx())
                                            if (h < 0) return@awaitEachGesture
                                            down.consume()
                                            val before = state
                                            var active = false
                                            gizmoHandle = h
                                            try {
                                                while (true) {
                                                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                                                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                                    ch.consume()
                                                    if (!ch.pressed) break
                                                    val d = ch.position - down.position
                                                    if (!active && d.getDistance() < 6f) continue
                                                    active = true
                                                    state = try {
                                                        if (onPoints) MeshState(MeshGizmo.applyPoints(before.mesh, ptSel, lay, h, d.x, d.y, snap, step, angle, c), before.sel)
                                                        else MeshGizmo.apply(before, lay, h, d.x, d.y, snap, step, angle, c)
                                                    } catch (e: IllegalArgumentException) {
                                                        message = e.message
                                                        before
                                                    }
                                                }
                                            } finally {
                                                gizmoHandle = -1
                                            }
                                            if (active && state !== before) {
                                                history.push(before)
                                                dirty = true
                                                message = null
                                            }
                                        }
                                    }
                                    .pointerInput(Unit) {
                                        detectTransformGestures { _, pan, zoom, _ ->
                                            when (dragMode) {
                                                1 -> {
                                                    val v = MeshView(cam, size.width.toFloat(), size.height.toFloat())
                                                    val upp = v.unitsPerPixel(cam.dist)
                                                    cam = cam.copy(
                                                        tx = cam.tx - v.right[0] * pan.x * upp + v.up[0] * pan.y * upp,
                                                        ty = cam.ty + v.up[1] * pan.y * upp,
                                                        tz = cam.tz - v.right[2] * pan.x * upp + v.up[2] * pan.y * upp,
                                                        dist = (cam.dist / zoom).coerceIn(0.6f, 80f)
                                                    )
                                                }
                                                2 -> {
                                                    val key = viewName
                                                    if (refImage != null && cam.ortho && MeshViews.find(key)?.ortho == true) {
                                                        val v = MeshView(cam, size.width.toFloat(), size.height.toFloat())
                                                        val upp = v.unitsPerPixel(cam.dist)
                                                        val old = refPlace[key] ?: floatArrayOf(0f, 0f, REF_WIDTH)
                                                        refPlace[key] = floatArrayOf(old[0] + pan.x * upp, old[1] - pan.y * upp, (old[2] * zoom).coerceIn(0.1f, 400f))
                                                    }
                                                }
                                                else -> {
                                                    if (viewName != "free") viewName = "free"
                                                    cam = cam.copy(
                                                        yaw = cam.yaw - pan.x * 0.01f,
                                                        pitch = (cam.pitch + pan.y * 0.01f).coerceIn(-MeshViews.TOP_PITCH, MeshViews.TOP_PITCH),
                                                        dist = (cam.dist / zoom).coerceIn(0.6f, 80f)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    .pointerInput(Unit) {
                                        detectTapGestures { p ->
                                            val view = MeshView(cam, size.width.toFloat(), size.height.toFloat())
                                            val reach = 26.dp.toPx()
                                            if (tab == 0 && pickMode == 1) {
                                                val hit = nearestPoint(state.mesh, view, candidatePoints(state.mesh, state.sel), p.x, p.y, reach)
                                                if (hit < 0) { if (!multi) ptSel = emptySet() }
                                                else ptSel = if (multi) (if (hit in ptSel) ptSel - hit else ptSel + hit) else setOf(hit)
                                            } else if (tab == 0 && pickMode == 2) {
                                                val hit = nearestEdge(state.mesh, view, candidateEdges(state.mesh, state.sel), p.x, p.y, reach)
                                                if (hit < 0L) { if (!multi) edgeSel = emptySet() }
                                                else edgeSel = if (multi) (if (hit in edgeSel) edgeSel - hit else edgeSel + hit) else setOf(hit)
                                            } else {
                                                // in the Animate tab the picture shows a pose, so a tap is looked up in that pose (the faces keep their numbers)
                                                val seen = if (tab == 1) MeshAnim.pose(state.mesh, clips.getOrNull(clipIdx), animTime) else state.mesh
                                                val hit = MeshScene.pick(seen, view, p.x, p.y)
                                                val sel = state.sel
                                                if (hit < 0) { if (!multi) pickOnly(emptySet()) }
                                                else if (multi) pickOnly(if (hit in sel) sel - hit else sel + hit)
                                                else { pickOnly(setOf(hit)); activePart = state.mesh.faces[hit].part }
                                            }
                                        }
                                    }
                            ) {
                                val view = MeshView(cam, size.width, size.height)
                                val tmp = FloatArray(3)
                                val tmp2 = FloatArray(3)
                                fun line(x1: Float, y1: Float, z1: Float, x2: Float, y2: Float, z2: Float, c: Color, w: Float) {
                                    if (view.project(x1, y1, z1, tmp) && view.project(x2, y2, z2, tmp2)) drawLine(c, Offset(tmp[0], tmp[1]), Offset(tmp2[0], tmp2[1]), strokeWidth = w)
                                }

                                val mesh = shown
                                val sel = state.sel
                                val creaseList = creaseMap
                                // the lit picture of the engine, over the grid and under the lines; the flat faces below stay as the
                                // fallback until it is ready, and as the picking and outline of the picked faces
                                val litNow = if (lit && !gpuShown) litPic else null
                                if (litNow != null) {
                                    drawImage(
                                        image = litNow,
                                        dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                                        filterQuality = FilterQuality.Low
                                    )
                                }
                                for (pf in MeshScene.visible(mesh, view)) {
                                    val base = mesh.faces[pf.index].color
                                    val fill = Color(
                                        ((base shr 16 and 255) * pf.light).toInt().coerceIn(0, 255),
                                        ((base shr 8 and 255) * pf.light).toInt().coerceIn(0, 255),
                                        ((base and 255) * pf.light).toInt().coerceIn(0, 255)
                                    )
                                    val path = Path()
                                    path.moveTo(pf.xs[0], pf.ys[0])
                                    for (k in 1 until pf.xs.size) path.lineTo(pf.xs[k], pf.ys[k])
                                    path.close()
                                    if (litNow == null && !(gpuShown && gpuReady)) {
                                        drawPath(path, fill)
                                        drawPath(path, Color(0x66000000), style = Stroke(width = 1f))
                                    }
                                    if (pf.index in sel) {
                                        drawPath(path, Color(0xFFFFC107).copy(alpha = 0.40f))
                                        drawPath(path, Color(0xFFFFC107), style = Stroke(width = 3f))
                                    }
                                    // sharp edges of this face as a light line; drawn with the face, so a nearer face covers them
                                    val cr = creaseList?.getOrNull(pf.index)
                                    if (cr != null) {
                                        var q = 0
                                        while (q + 1 < cr.size) {
                                            val pa = cr[q] * 3
                                            val pb = cr[q + 1] * 3
                                            line(mesh.pos[pa], mesh.pos[pa + 1], mesh.pos[pa + 2], mesh.pos[pb], mesh.pos[pb + 1], mesh.pos[pb + 2], Color(0x99FFFFFF), 1.6f)
                                            q += 2
                                        }
                                    }
                                }
                                // the pivot of every part, a small cross (orange for the chosen part)
                                if (!mesh.hasDefaultParts()) {
                                    val chosen = activePart.coerceIn(0, mesh.parts.size - 1)
                                    for (pi in mesh.parts.indices) {
                                        val pt = mesh.parts[pi]
                                        val pc = if (pi == chosen) Color(0xFFFF9800) else Color(0xFFB0BEC5)
                                        line(pt.px - 0.2f, pt.py, pt.pz, pt.px + 0.2f, pt.py, pt.pz, pc, 3f)
                                        line(pt.px, pt.py - 0.2f, pt.pz, pt.px, pt.py + 0.2f, pt.pz, pc, 3f)
                                        line(pt.px, pt.py, pt.pz - 0.2f, pt.px, pt.py, pt.pz + 0.2f, pc, 3f)
                                    }
                                }
                                // the points or edges that a tap can pick (Pick: Points or Edges), the picked ones bigger and orange
                                if (tab == 0 && pickMode == 1) {
                                    val picked = ptSel
                                    for (v in candidatePoints(mesh, sel)) {
                                        if (view.project(mesh.pos[v * 3], mesh.pos[v * 3 + 1], mesh.pos[v * 3 + 2], tmp)) {
                                            if (v in picked) drawCircle(Color(0xFFFFC107), 9f, Offset(tmp[0], tmp[1]))
                                            else drawCircle(Color(0xCCFFFFFF), 4f, Offset(tmp[0], tmp[1]))
                                        }
                                    }
                                } else if (tab == 0 && pickMode == 2) {
                                    val picked = edgeSel
                                    for (e in candidateEdges(mesh, sel)) {
                                        val pa = MeshPoints.edgeA(e)
                                        val pb = MeshPoints.edgeB(e)
                                        val on = e in picked
                                        line(
                                            mesh.pos[pa * 3], mesh.pos[pa * 3 + 1], mesh.pos[pa * 3 + 2], mesh.pos[pb * 3], mesh.pos[pb * 3 + 1], mesh.pos[pb * 3 + 2],
                                            if (on) Color(0xFFFFC107) else Color(0x88FFFFFF), if (on) 5f else 1.5f
                                        )
                                    }
                                }
                                // the handles on the picked faces
                                if (gizmoMode != MeshGizmo.OFF && tab == 0 && ((pickMode == 0 && sel.isNotEmpty()) || (pickMode == 1 && ptSel.isNotEmpty()))) {
                                    val gc = if (pickMode == 1) MeshGizmo.centerOfPoints(mesh, ptSel) else MeshGizmo.center(mesh, sel)
                                    val lay = if (gc != null) MeshGizmo.layout(gizmoMode, gc, view) else null
                                    if (gc != null && lay != null) {
                                        val p1 = FloatArray(3)
                                        val p2 = FloatArray(3)
                                        for (a in 0 until 3) {
                                            val col = if (gizmoHandle == a) GIZMO_ACTIVE else AXIS_COLORS[a]
                                            if (gizmoMode == MeshGizmo.TURN) {
                                                for (k in 0 until 36) {
                                                    MeshGizmo.ringPoint(gc, lay.len, a, k * 0.17453292f, p1)
                                                    MeshGizmo.ringPoint(gc, lay.len, a, (k + 1) * 0.17453292f, p2)
                                                    line(p1[0], p1[1], p1[2], p2[0], p2[1], p2[2], col.copy(alpha = 0.8f), 2.5f)
                                                }
                                            } else {
                                                drawLine(col, Offset(lay.cx, lay.cy), Offset(lay.hx[a], lay.hy[a]), strokeWidth = 4f)
                                            }
                                            if (lay.perUnit[a] > 0f) {
                                                if (gizmoMode == MeshGizmo.SCALE) drawRect(col, Offset(lay.hx[a] - 9f, lay.hy[a] - 9f), Size(18f, 18f))
                                                else drawCircle(col, 11f, Offset(lay.hx[a], lay.hy[a]))
                                            }
                                        }
                                        if (gizmoMode == MeshGizmo.SCALE) {
                                            drawRect(if (gizmoHandle == MeshGizmo.CENTER) GIZMO_ACTIVE else Color.White, Offset(lay.cx - 8f, lay.cy - 8f), Size(16f, 16f))
                                        }
                                    }
                                }
                            }
                            val m = state.mesh
                            Column(Modifier.align(Alignment.TopStart).padding(8.dp)) {
                                Text(
                                    uiL("${m.faces.size} faces · ${m.triangleCount} triangles · ${state.sel.size} picked", "граней: ${m.faces.size} · треугольников: ${m.triangleCount} · выбрано: ${state.sel.size}"),
                                    fontSize = 11.sp, color = Color(0xCCFFFFFF)
                                )
                                Text(
                                    (if (viewName == "free") uiL("Free view", "Свободный вид") else uiL("View: ", "Вид: ") + viewTitle(viewName)) +
                                        (if (cam.ortho) uiL(" (flat)", " (плоский)") else uiL(" (perspective)", " (перспектива)")),
                                    fontSize = 11.sp, color = Color(0xCCFFFFFF)
                                )
                                if (tab == 0 && m.parts.any { it.mods.isNotEmpty() }) Text(
                                    uiL("Modifiers: the Lit view shows their result.", "Модификаторы: результат виден в режиме Lit."),
                                    fontSize = 11.sp, color = Color(0xFF80CBC4)
                                )
                                if (tab == 0 && pickMode != 0) Text(
                                    if (pickMode == 1) uiL("${ptSel.size} points picked", "выбрано точек: ${ptSel.size}") else uiL("${edgeSel.size} edges picked", "выбрано рёбер: ${edgeSel.size}"),
                                    fontSize = 11.sp, color = Color(0xFFFFC107)
                                )
                                if (tab == 1) {
                                    val cl = clips.getOrNull(clipIdx)
                                    Text(
                                        if (cl == null) uiL("No clip yet", "Клипа ещё нет") else String.format(java.util.Locale.US, "%s  %.2f / %.2f s", cl.name, animTime, cl.duration),
                                        fontSize = 11.sp, color = Color(0xFF80CBC4)
                                    )
                                }
                                if (m.triangleCount > ModelInspector.TRIANGLES_BIG) Text(
                                    uiL("Many triangles for a cheap phone.", "Много треугольников для слабого телефона."),
                                    fontSize = 11.sp, color = Color(0xFFFFB74D)
                                )
                            }
                            if (m.isEmpty()) Text(
                                uiL("Add a shape to start (Box, Cylinder, Wedge or Plane).", "Добавьте фигуру, чтобы начать (Box, Cylinder, Wedge или Plane)."),
                                Modifier.align(Alignment.Center).padding(24.dp), fontSize = 13.sp, color = Color(0xAAFFFFFF)
                            )
                            message?.let {
                                Text(it, Modifier.align(Alignment.BottomStart).padding(8.dp), fontSize = 12.sp, color = Color(0xFFFFB4AB))
                            }
                        }
                    }

                    val tools: @Composable (Modifier) -> Unit = { mod ->
                        Column(mod.verticalScroll(rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                MeshBtn(uiL("Model", "Модель"), Modifier.weight(1f), selected = tab == 0) { tab = 0; playing = false }
                                MeshBtn(uiL("Animate", "Анимация"), Modifier.weight(1f), selected = tab == 1) { tab = 1 }
                            }
                            if (tab == 1) {
                                val clip = clips.getOrNull(clipIdx)
                                val parts = state.mesh.parts
                                val apNow = activePart.coerceIn(0, parts.size - 1)
                                val partName = parts[apNow].name
                                MeshLabel(uiL("Clips (an animation of the parts: a turret turn, a walk cycle)", "Клипы (анимация деталей: поворот башни, ходьба)"))
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    for (i in clips.indices) MeshBtn(clips[i].name, selected = i == clipIdx) { clipIdx = i; animTime = 0f; playing = false }
                                    MeshBtn(uiL("+ New clip", "+ Новый клип")) { if (clips.size >= MeshAnim.MAX_CLIPS) message = uiL("A mesh has ${MeshAnim.MAX_CLIPS} clips at the most.", "В сетке не больше ${MeshAnim.MAX_CLIPS} клипов.") else namingClip = true }
                                }
                                if (clip == null) {
                                    MeshLabel(uiL("Make a clip, then pick a part, move the time and turn, move or scale the part: every tap sets a key.", "Создайте клип, выберите деталь, сдвиньте время и поворачивайте, двигайте или масштабируйте деталь: каждое нажатие ставит ключ."))
                                    return@Column
                                }
                                MeshLabel(uiL("Length and loop", "Длина и повтор"))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    for (d in DURATIONS) MeshBtn("$d s", Modifier.weight(1f), selected = abs(clip.duration - d) < 0.001f) { setClip(MeshAnim.withDuration(clip, d)) }
                                    MeshBtn(uiL("Loop", "Повтор"), Modifier.weight(1f), selected = clip.loop) { setClip(MeshClip(clip.name, clip.duration, !clip.loop, clip.tracks)) }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    MeshBtn(if (playing) uiL("Pause", "Пауза") else uiL("Play", "Играть"), Modifier.weight(2f), selected = playing) {
                                        if (!playing && !clip.loop && animTime >= clip.duration) animTime = 0f
                                        playing = !playing
                                    }
                                    for (sp in SPEEDS) MeshBtn("${sp}x", Modifier.weight(1f), selected = playSpeed == sp) { playSpeed = sp }
                                }
                                Slider(
                                    value = animTime.coerceIn(0f, clip.duration),
                                    onValueChange = { animTime = it; playing = false },
                                    valueRange = 0f..clip.duration
                                )
                                MeshLabel(String.format(java.util.Locale.US, "%.2f s / %.2f s", animTime, clip.duration))
                                MeshLabel(uiL("Part (a chip picks it; the keys below are its keys)", "Деталь (нажатие выбирает; ниже её ключи)"))
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    for (i in parts.indices) MeshBtn(parts[i].name, selected = i == apNow) { activePart = i; pickOnly(state.mesh.facesOf(i).toSet()) }
                                }
                                val track = clip.trackOf(partName)
                                if (track == null || track.keys.isEmpty()) {
                                    MeshLabel(uiL("$partName has no keys in this clip: it stands still.", "У детали $partName нет ключей в этом клипе: она стоит на месте."))
                                } else {
                                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        for (k in track.keys) MeshBtn(String.format(java.util.Locale.US, "%.2f", k.t), selected = abs(k.t - animTime) <= MeshAnim.SAME) { animTime = k.t; playing = false }
                                    }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    MeshBtn(uiL("Key here", "Ключ здесь"), Modifier.weight(1f)) { editPose { } }
                                    MeshBtn(uiL("Delete key", "Убрать ключ"), Modifier.weight(1f), enabled = track != null) {
                                        val made = MeshAnim.deleteKey(clip, partName, animTime)
                                        if (made === clip) message = uiL("There is no key at this time.", "В это время нет ключа.") else { setClip(made); message = null }
                                    }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    MeshBtn(uiL("Close loop", "Замкнуть"), Modifier.weight(1f), enabled = track != null) {
                                        try { setClip(MeshAnim.setKey(clip, partName, clip.duration, MeshAnim.sample(track, 0f))); message = null } catch (e: IllegalArgumentException) { message = e.message }
                                    }
                                    MeshBtn(uiL("Clear part", "Очистить"), Modifier.weight(1f), enabled = track != null) { setClip(MeshAnim.clearTrack(clip, partName)) }
                                    MeshBtn(uiL("Delete clip", "Удалить клип"), Modifier.weight(1f)) {
                                        clips = clips.filterIndexed { k, _ -> k != clipIdx }
                                        clipIdx = 0; animTime = 0f; playing = false; dirty = true
                                    }
                                }
                                val here = MeshAnim.keyAt(clip, partName, animTime)
                                MeshLabel(uiL("Easing from this key to the next", "Плавность до следующего ключа"))
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    MeshAnim.EASES.forEachIndexed { i, name ->
                                        MeshBtn(name, enabled = here != null, selected = here?.ease == i) { setClip(MeshAnim.setEase(clip, partName, animTime, i)) }
                                    }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    MeshBtn(uiL("Copy pose", "Копировать позу"), Modifier.weight(1f)) { poseCopy = MeshAnim.sample(track, animTime) }
                                    MeshBtn(uiL("Paste", "Вставить"), Modifier.weight(1f), enabled = poseCopy != null) {
                                        poseCopy?.let { c -> editPose { v -> c.copyInto(v) } }
                                    }
                                    MeshBtn(uiL("Paste mirrored", "Зеркально"), Modifier.weight(1f), enabled = poseCopy != null) {
                                        poseCopy?.let { c -> editPose { v -> MeshAnim.mirrorPose(c).copyInto(v) } }
                                    }
                                }
                                MeshLabel(uiL("Each tap sets a key for the picked part at this time (Step moves, Turn degrees turn, 10 % scales). Keys are not part of Undo.", "Каждое нажатие ставит ключ выбранной детали в это время (шаг двигает, градусы поворачивают, 10 % меняют размер). Ключи не входят в Отмену."))
                                MeshLabel(uiL("Move (Step)", "Двигать (шаг)"))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    MeshBtn("−X", Modifier.weight(1f)) { editPose { it[0] -= step } }
                                    MeshBtn("−Y", Modifier.weight(1f)) { editPose { it[1] -= step } }
                                    MeshBtn("−Z", Modifier.weight(1f)) { editPose { it[2] -= step } }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    MeshBtn("+X", Modifier.weight(1f)) { editPose { it[0] += step } }
                                    MeshBtn("+Y", Modifier.weight(1f)) { editPose { it[1] += step } }
                                    MeshBtn("+Z", Modifier.weight(1f)) { editPose { it[2] += step } }
                                }
                                MeshLabel(uiL("Turn round the pivot (degrees a tap)", "Поворот вокруг оси (градусов за нажатие)"))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    for (a in ANGLES) MeshBtn(a.toInt().toString(), Modifier.weight(1f), selected = angle == a) { angle = a }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    MeshBtn("X −", Modifier.weight(1f)) { editPose { it[3] -= angle } }
                                    MeshBtn("Y −", Modifier.weight(1f)) { editPose { it[4] -= angle } }
                                    MeshBtn("Z −", Modifier.weight(1f)) { editPose { it[5] -= angle } }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    MeshBtn("X +", Modifier.weight(1f)) { editPose { it[3] += angle } }
                                    MeshBtn("Y +", Modifier.weight(1f)) { editPose { it[4] += angle } }
                                    MeshBtn("Z +", Modifier.weight(1f)) { editPose { it[5] += angle } }
                                }
                                MeshLabel(uiL("Scale (10 % a tap)", "Размер (10 % за нажатие)"))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    MeshBtn(uiL("All −", "Всё −"), Modifier.weight(1f)) { editPose { for (q in 6..8) it[q] /= SCALE_FACTOR } }
                                    MeshBtn(uiL("All +", "Всё +"), Modifier.weight(1f)) { editPose { for (q in 6..8) it[q] *= SCALE_FACTOR } }
                                    MeshBtn(uiL("Reset", "Сброс"), Modifier.weight(1f)) { editPose { for (q in 0..8) it[q] = MeshAnim.REST[q] } }
                                }
                                MeshLabel(uiL("The clips are saved in the mesh file and in the .glb, so a game can play them by name.", "Клипы сохраняются в файле сетки и в .glb: игра может играть их по имени."))
                                return@Column
                            }
                            val any = state.sel.isNotEmpty()
                            MeshLabel(uiL("View (Front, Back, Left, Right and Top are flat)", "Вид (спереди, сзади, слева, справа и сверху — плоские)"))
                            for (rowViews in MeshViews.ALL.chunked(3)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    for (p in rowViews) MeshBtn(viewTitle(p.name), Modifier.weight(1f), selected = viewName == p.name) { setView(p) }
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                MeshBtn(uiL("Flat", "Плоск."), Modifier.weight(1f), selected = cam.ortho) { cam = cam.copy(ortho = !cam.ortho) }
                                MeshBtn(uiL("Orbit", "Вращ."), Modifier.weight(1f), selected = dragMode == 0) { dragMode = 0 }
                                MeshBtn(uiL("Pan", "Сдвиг"), Modifier.weight(1f), selected = dragMode == 1) { dragMode = 1 }
                                MeshBtn(uiL("Image", "Фото"), Modifier.weight(1f), selected = dragMode == 2) { dragMode = 2 }
                            }
                            MeshLabel(uiL("One finger: Orbit turns the view, Pan slides it, Image moves the reference picture. Two fingers pinch to zoom (or resize the picture).", "Один палец: Вращ. крутит вид, Сдвиг двигает его, Фото двигает картинку-образец. Два пальца: масштаб (или размер картинки)."))
                            MeshLabel(uiL("Handles on the picked faces (drag them)", "Рычаги на выбранных гранях (тяните)"))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                MeshBtn(uiL("Off", "Выкл"), Modifier.weight(1f), selected = gizmoMode == MeshGizmo.OFF) { gizmoMode = MeshGizmo.OFF }
                                MeshBtn(uiL("Move", "Двиг."), Modifier.weight(1f), selected = gizmoMode == MeshGizmo.MOVE) { gizmoMode = MeshGizmo.MOVE }
                                MeshBtn(uiL("Turn", "Пов."), Modifier.weight(1f), selected = gizmoMode == MeshGizmo.TURN) { gizmoMode = MeshGizmo.TURN }
                                MeshBtn(uiL("Scale", "Разм."), Modifier.weight(1f), selected = gizmoMode == MeshGizmo.SCALE) { gizmoMode = MeshGizmo.SCALE }
                            }
                            MeshBtn(
                                uiL("Snap: the Step, the Turn degrees, 10 %", "Привязка: шаг, градусы поворота, 10 %"),
                                Modifier.fillMaxWidth(), selected = snap
                            ) { snap = !snap }
                            MeshBtn(uiL("Edge lines (light lines on sharp edges)", "Линии рёбер (светлые линии на резких рёбрах)"), Modifier.fillMaxWidth(), selected = edgeLines) { edgeLines = !edgeLines }
                            MeshLabel(uiL("Look: the model as the engine draws it (lit)", "Вид: модель, как её рисует движок (со светом)"))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                MeshBtn(uiL("Lit", "Свет"), Modifier.weight(1f), selected = lit) { lit = !lit }
                                MeshBtn(uiL("Sun", "Солнце"), Modifier.weight(1f), enabled = lit, selected = sunLight) { sunLight = true }
                                MeshBtn(uiL("Camera light", "Свет камеры"), Modifier.weight(1f), enabled = lit, selected = !sunLight) { sunLight = false }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                MeshBtn(uiL("GPU view", "GPU-вид"), Modifier.weight(1f), enabled = lit, selected = gpu) { gpu = !gpu; gpuProblem = null }
                                MeshBtn(uiL("Shadow", "Тень"), Modifier.weight(1f), enabled = lit && gpu && sunLight, selected = gpuShadow) { gpuShadow = !gpuShadow }
                            }
                            if (gpuShown && gpuReady) MeshLabel(uiL("Drawn by the GPU, with the sun's shadow.", "Рисует GPU, с тенью от солнца."))
                            gpuProblem?.let { MeshLabel(uiL("The GPU view could not be used ($it). The CPU picture is shown.", "GPU-вид не удалось использовать ($it). Показана картинка с процессора.")) }
                            litNote?.let { MeshLabel(uiL("The lit view could not be made: $it", "Вид со светом не получился: $it")) }
                            MeshLabel(uiL("Reference picture (a drawing to trace; shown in the flat views)", "Картинка-образец (рисунок для обводки; видна в плоских видах)"))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                MeshBtn(uiL("Pick picture", "Выбрать"), Modifier.weight(2f)) { pickImage.launch(arrayOf("image/*")) }
                                MeshBtn(uiL("Remove", "Убрать"), Modifier.weight(1f), enabled = refImage != null) { refImage = null; refName = "" }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                for (al in listOf(0.25f, 0.5f, 0.75f, 1f)) MeshBtn("${(al * 100).toInt()} %", Modifier.weight(1f), enabled = refImage != null, selected = refAlpha == al) { refAlpha = al }
                            }
                            if (refName.isNotEmpty()) MeshLabel(refName)
                            MeshLabel(uiL("Pick", "Выбор"))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                MeshBtn(uiL("All", "Все"), Modifier.weight(1f)) { pickOnly(MeshOps.selectAll(state).sel) }
                                MeshBtn(uiL("None", "Снять"), Modifier.weight(1f)) { pickOnly(emptySet()) }
                                MeshBtn(uiL("Piece", "Деталь"), Modifier.weight(1f), enabled = any) { pickOnly(MeshOps.piece(state).sel) }
                                MeshBtn(uiL("Multi", "Много"), Modifier.weight(1f), selected = multi) { multi = !multi }
                            }
                            MeshLabel(uiL("A tap picks", "Нажатие выбирает"))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                MeshBtn(uiL("Faces", "Грани"), Modifier.weight(1f), selected = pickMode == 0) { pickMode = 0 }
                                MeshBtn(uiL("Points", "Точки"), Modifier.weight(1f), selected = pickMode == 1) { pickMode = 1 }
                                MeshBtn(uiL("Edges", "Рёбра"), Modifier.weight(1f), selected = pickMode == 2) { pickMode = 2 }
                            }
                            if (pickMode != 0) {
                                val vc = state.mesh.vertexCount
                                val pts = (if (pickMode == 1) ptSel.toList() else edgeSel.flatMap { listOf(MeshPoints.edgeA(it), MeshPoints.edgeB(it)) }).filter { it < vc }.distinct()
                                val anyP = pts.isNotEmpty()
                                MeshLabel(
                                    (if (pickMode == 1) uiL("${ptSel.size} points picked", "выбрано точек: ${ptSel.size}") else uiL("${edgeSel.size} edges picked", "выбрано рёбер: ${edgeSel.size}")) +
                                        uiL(". Move them by the Step:", ". Двигать на шаг:")
                                )
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    MeshBtn("−X", Modifier.weight(1f), enabled = anyP) { change(true) { MeshState(MeshPoints.movePoints(it.mesh, pts, -step, 0f, 0f), it.sel) } }
                                    MeshBtn("−Y", Modifier.weight(1f), enabled = anyP) { change(true) { MeshState(MeshPoints.movePoints(it.mesh, pts, 0f, -step, 0f), it.sel) } }
                                    MeshBtn("−Z", Modifier.weight(1f), enabled = anyP) { change(true) { MeshState(MeshPoints.movePoints(it.mesh, pts, 0f, 0f, -step), it.sel) } }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    MeshBtn("+X", Modifier.weight(1f), enabled = anyP) { change(true) { MeshState(MeshPoints.movePoints(it.mesh, pts, step, 0f, 0f), it.sel) } }
                                    MeshBtn("+Y", Modifier.weight(1f), enabled = anyP) { change(true) { MeshState(MeshPoints.movePoints(it.mesh, pts, 0f, step, 0f), it.sel) } }
                                    MeshBtn("+Z", Modifier.weight(1f), enabled = anyP) { change(true) { MeshState(MeshPoints.movePoints(it.mesh, pts, 0f, 0f, step), it.sel) } }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    MeshBtn(uiL("Weld", "Слить"), Modifier.weight(1f), enabled = pts.size >= 2) { change { MeshState(MeshPoints.weld(it.mesh, pts), emptySet()) } }
                                    MeshBtn(uiL("Delete faces", "Удалить грани"), Modifier.weight(1f), enabled = anyP) { change { MeshState(MeshPoints.deletePoints(it.mesh, pts), emptySet()) } }
                                    MeshBtn(uiL("None", "Снять"), Modifier.weight(1f)) { ptSel = emptySet(); edgeSel = emptySet() }
                                }
                                if (pickMode == 2) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        MeshBtn(uiL("Bevel edges", "Фаска"), Modifier.weight(1f), enabled = edgeSel.isNotEmpty()) { bevelEdges(edgeSel.toList()) }
                                        MeshBtn(uiL("Pick sharp", "Острые"), Modifier.weight(1f), enabled = !state.mesh.isEmpty()) { edgeSel = MeshPoints.sharp(state.mesh, state.sel, 35f).toSet() }
                                        MeshBtn(uiL("Pick outline", "Контур"), Modifier.weight(1f), enabled = any) { edgeSel = MeshPoints.outline(state.mesh, state.sel).toSet() }
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        MeshBtn(uiL("Loop cut (pick one edge)", "Разрез петлёй (одно ребро)"), Modifier.weight(1f), enabled = edgeSel.size == 1) { loopCut(edgeSel.first()) }
                                    }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    MeshBtn(uiL("Knife (2 points)", "Нож (2 точки)"), Modifier.weight(1f), enabled = pickMode == 1 && ptSel.size == 2) {
                                        val l = ptSel.toList()
                                        cutTool { MeshCut.knifePoints(it, l[0], l[1]) }
                                    }
                                    MeshBtn(uiL("Knife (2 edges)", "Нож (2 ребра)"), Modifier.weight(1f), enabled = pickMode == 2 && edgeSel.size == 2) {
                                        val l = edgeSel.toList()
                                        cutTool { MeshCut.knifeEdges(it, l[0], l[1]) }
                                    }
                                }
                                MeshLabel(uiL("Merge (joins the picked points, or all points, that are closer than this)", "Слияние (соединяет выбранные точки, или все, ближе этого расстояния)"))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    for (d in MERGE_DISTANCES) MeshBtn(d.toString(), Modifier.weight(1f), selected = mergeDist == d) { mergeDist = d }
                                    MeshBtn(uiL("Merge", "Слить"), Modifier.weight(1.4f), enabled = !state.mesh.isEmpty()) {
                                        cutTool { MeshCut.mergeNear(it, if (pts.isEmpty()) null else pts, mergeDist) }
                                    }
                                }
                                if (vc > MAX_SHOWN_POINTS) MeshLabel(uiL("Many points: only those of the picked faces are shown.", "Много точек: показаны только точки выбранных граней."))
                            }
                            MeshLabel(uiL("Add a shape", "Добавить фигуру"))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                MeshBtn("Box", Modifier.weight(1f)) { addShape("box") }
                                MeshBtn("Cyl.", Modifier.weight(1f)) { addShape("cylinder") }
                                MeshBtn("Wedge", Modifier.weight(1f)) { addShape("wedge") }
                                MeshBtn("Plane", Modifier.weight(1f)) { addShape("plane") }
                            }
                            MeshLabel(uiL("Step (one tap moves this far)", "Шаг (одно нажатие)"))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                for (s in STEPS) MeshBtn(if (s >= 1f) "1" else s.toString(), Modifier.weight(1f), selected = step == s) { step = s }
                            }
                            MeshLabel(uiL("Move", "Двигать"))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                MeshBtn("−X", Modifier.weight(1f), enabled = any) { change { MeshOps.move(it, -step, 0f, 0f) } }
                                MeshBtn("−Y", Modifier.weight(1f), enabled = any) { change { MeshOps.move(it, 0f, -step, 0f) } }
                                MeshBtn("−Z", Modifier.weight(1f), enabled = any) { change { MeshOps.move(it, 0f, 0f, -step) } }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                MeshBtn("+X", Modifier.weight(1f), enabled = any) { change { MeshOps.move(it, step, 0f, 0f) } }
                                MeshBtn("+Y", Modifier.weight(1f), enabled = any) { change { MeshOps.move(it, 0f, step, 0f) } }
                                MeshBtn("+Z", Modifier.weight(1f), enabled = any) { change { MeshOps.move(it, 0f, 0f, step) } }
                            }
                            MeshLabel(uiL("Scale (10 % a tap)", "Размер (10 % за нажатие)"))
                            val down = 1f / SCALE_FACTOR
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                MeshBtn("X −", Modifier.weight(1f), enabled = any) { change { MeshOps.scale(it, down, 1f, 1f) } }
                                MeshBtn("Y −", Modifier.weight(1f), enabled = any) { change { MeshOps.scale(it, 1f, down, 1f) } }
                                MeshBtn("Z −", Modifier.weight(1f), enabled = any) { change { MeshOps.scale(it, 1f, 1f, down) } }
                                MeshBtn(uiL("All −", "Всё −"), Modifier.weight(1f), enabled = any) { change { MeshOps.scale(it, down, down, down) } }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                MeshBtn("X +", Modifier.weight(1f), enabled = any) { change { MeshOps.scale(it, SCALE_FACTOR, 1f, 1f) } }
                                MeshBtn("Y +", Modifier.weight(1f), enabled = any) { change { MeshOps.scale(it, 1f, SCALE_FACTOR, 1f) } }
                                MeshBtn("Z +", Modifier.weight(1f), enabled = any) { change { MeshOps.scale(it, 1f, 1f, SCALE_FACTOR) } }
                                MeshBtn(uiL("All +", "Всё +"), Modifier.weight(1f), enabled = any) { change { MeshOps.scale(it, SCALE_FACTOR, SCALE_FACTOR, SCALE_FACTOR) } }
                            }
                            MeshLabel(uiL("Extrude (along the face, by the step)", "Выдавить (вдоль грани, на шаг)"))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                MeshBtn(uiL("Out", "Наружу"), Modifier.weight(1f), enabled = any) { change { MeshOps.extrude(it, step) } }
                                MeshBtn(uiL("In", "Внутрь"), Modifier.weight(1f), enabled = any) { change { MeshOps.extrude(it, -step) } }
                                MeshBtn(uiL("Delete", "Удалить"), Modifier.weight(1f), enabled = any) { change { MeshOps.delete(it) } }
                            }
                            MeshLabel(uiL("Bridge (pick two faces with the same number of corners: a ring of faces joins them and they go)", "Мост (две грани с одинаковым числом углов: кольцо граней соединяет их, сами грани убираются)"))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                MeshBtn(uiL("Bridge", "Мост"), Modifier.weight(1f), enabled = state.sel.size == 2) {
                                    val l = state.sel.sorted()
                                    cutTool { MeshCut.bridge(it, l[0], l[1]) }
                                }
                            }
                            MeshLabel(uiL("Inset (a panel on each picked face, the border is the step)", "Врезка (панель на каждой выбранной грани, рамка равна шагу)"))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                MeshBtn(uiL("Raised", "Выступ"), Modifier.weight(1f), enabled = any) { change { MeshOps.inset(it, step, step * 0.5f) } }
                                MeshBtn(uiL("Sunk", "Впадина"), Modifier.weight(1f), enabled = any) { change { MeshOps.inset(it, step, -step * 0.5f) } }
                                MeshBtn(uiL("Flat", "Плоско"), Modifier.weight(1f), enabled = any) { change { MeshOps.inset(it, step, 0f) } }
                            }
                            MeshLabel(uiL("Bevel (the width is the Step; cuts the sharp edges of the picked faces, or of all faces when none are picked)", "Фаска (ширина равна шагу; срезает острые рёбра выбранных граней или всех граней, если ничего не выбрано)"))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                MeshBtn(uiL("Sharp edges", "Острые рёбра"), Modifier.weight(1f), enabled = !state.mesh.isEmpty()) { bevelEdges(MeshPoints.sharp(state.mesh, state.sel, 35f)) }
                                MeshBtn(uiL("Outline", "Контур"), Modifier.weight(1f), enabled = any) { bevelEdges(MeshPoints.outline(state.mesh, state.sel)) }
                            }
                            MeshLabel(uiL("Bake shadow (darkens corners and gaps in the face colours; picked faces, or all)", "Запечь тень (затемняет углы и щели в цветах граней; выбранные или все)"))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                for (sv in listOf(0.5f, 1f, 1.5f)) MeshBtn(sv.toString(), Modifier.weight(1f), selected = shadowStrength == sv) { shadowStrength = sv }
                                MeshBtn(uiL("Bake", "Запечь"), Modifier.weight(1.4f), enabled = !state.mesh.isEmpty() && !busy) { bake() }
                            }
                            MeshLabel(uiL("Turn (degrees a tap, round the middle of the picked faces)", "Повернуть (градусов за нажатие, вокруг центра выбранных граней)"))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                for (a in ANGLES) MeshBtn(a.toInt().toString(), Modifier.weight(1f), selected = angle == a) { angle = a }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                MeshBtn("X −", Modifier.weight(1f), enabled = any) { change { MeshOps.rotate(it, -angle, 0f, 0f) } }
                                MeshBtn("Y −", Modifier.weight(1f), enabled = any) { change { MeshOps.rotate(it, 0f, -angle, 0f) } }
                                MeshBtn("Z −", Modifier.weight(1f), enabled = any) { change { MeshOps.rotate(it, 0f, 0f, -angle) } }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                MeshBtn("X +", Modifier.weight(1f), enabled = any) { change { MeshOps.rotate(it, angle, 0f, 0f) } }
                                MeshBtn("Y +", Modifier.weight(1f), enabled = any) { change { MeshOps.rotate(it, 0f, angle, 0f) } }
                                MeshBtn("Z +", Modifier.weight(1f), enabled = any) { change { MeshOps.rotate(it, 0f, 0f, angle) } }
                            }
                            MeshLabel(uiL("Mirror (a copy across the x, y or z plane through the origin)", "Зеркало (копия через плоскость x, y или z через начало)"))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                MeshBtn("X", Modifier.weight(1f), enabled = any) { change { MeshOps.mirror(it, 0) } }
                                MeshBtn("Y", Modifier.weight(1f), enabled = any) { change { MeshOps.mirror(it, 1) } }
                                MeshBtn("Z", Modifier.weight(1f), enabled = any) { change { MeshOps.mirror(it, 2) } }
                            }
                            MeshLabel(uiL("Array (pieces in all, each one step further)", "Массив (всего штук, каждая на шаг дальше)"))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                for (c in ARRAY_COUNTS) MeshBtn(c.toString(), Modifier.weight(1f), selected = arrayCount == c) { arrayCount = c }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                MeshBtn("−X", Modifier.weight(1f), enabled = any) { change { MeshOps.array(it, arrayCount, -step, 0f, 0f) } }
                                MeshBtn("−Y", Modifier.weight(1f), enabled = any) { change { MeshOps.array(it, arrayCount, 0f, -step, 0f) } }
                                MeshBtn("−Z", Modifier.weight(1f), enabled = any) { change { MeshOps.array(it, arrayCount, 0f, 0f, -step) } }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                MeshBtn("+X", Modifier.weight(1f), enabled = any) { change { MeshOps.array(it, arrayCount, step, 0f, 0f) } }
                                MeshBtn("+Y", Modifier.weight(1f), enabled = any) { change { MeshOps.array(it, arrayCount, 0f, step, 0f) } }
                                MeshBtn("+Z", Modifier.weight(1f), enabled = any) { change { MeshOps.array(it, arrayCount, 0f, 0f, step) } }
                            }
                            MeshLabel(uiL("Parts (a chip picks the part's faces; new shapes go into it)", "Детали (нажатие выбирает грани детали; новые фигуры идут в неё)"))
                            val ap = activePart.coerceIn(0, state.mesh.parts.size - 1)
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                for (i in state.mesh.parts.indices) MeshBtn(state.mesh.parts[i].name, selected = i == ap) {
                                    activePart = i
                                    pickOnly(state.mesh.facesOf(i).toSet())
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                MeshBtn(uiL("New part", "Новая деталь"), Modifier.weight(1f), enabled = any) { namingPart = true }
                                MeshBtn(uiL("Move picked here", "Выбранное сюда"), Modifier.weight(1f), enabled = any) { change { MeshOps.moveToPart(it, ap) } }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                MeshBtn(uiL("Pivot: middle", "Ось: центр"), Modifier.weight(1f)) {
                                    change { val q = MeshOps.pivotSpot(it.mesh, ap, "middle"); MeshOps.setPivot(it, ap, q[0], q[1], q[2]) }
                                }
                                MeshBtn(uiL("Pivot: bottom", "Ось: низ"), Modifier.weight(1f)) {
                                    change { val q = MeshOps.pivotSpot(it.mesh, ap, "bottom"); MeshOps.setPivot(it, ap, q[0], q[1], q[2]) }
                                }
                                MeshBtn(uiL("Pivot: 0", "Ось: 0"), Modifier.weight(1f)) {
                                    change { val q = MeshOps.pivotSpot(it.mesh, ap, "origin"); MeshOps.setPivot(it, ap, q[0], q[1], q[2]) }
                                }
                            }
                            val parentNow = state.mesh.parts[ap].parent
                            Box(Modifier.fillMaxWidth()) {
                                MeshBtn(
                                    uiL("Sits on: ", "Стоит на: ") + (if (parentNow >= 0) (state.mesh.parts.getOrNull(parentNow)?.name ?: "-") else uiL("nothing", "ничём")),
                                    Modifier.fillMaxWidth()
                                ) { parentMenu = true }
                                DropdownMenu(expanded = parentMenu, onDismissRequest = { parentMenu = false }) {
                                    DropdownMenuItem(text = { Text(uiL("Nothing", "Ничём")) }, onClick = { parentMenu = false; change { MeshOps.setParent(it, ap, -1) } })
                                    for (i in state.mesh.parts.indices) {
                                        if (i != ap) DropdownMenuItem(text = { Text(state.mesh.parts[i].name) }, onClick = { parentMenu = false; change { MeshOps.setParent(it, ap, i) } })
                                    }
                                }
                            }
                            MeshLabel(uiL("Modifiers of the chosen part (they stay on the part; the Lit view and the .glb show the result, Apply makes it real)", "Модификаторы выбранной детали (остаются на детали; результат виден в Lit и в .glb, Применить делает его настоящим)"))
                            val apMods = state.mesh.parts[ap].mods
                            MeshLabel(if (apMods.isEmpty()) uiL("None on ${state.mesh.parts[ap].name}.", "На ${state.mesh.parts[ap].name} нет модификаторов.") else state.mesh.parts[ap].name + ": " + apMods.joinToString(", ") { it.label() })
                            MeshLabel(uiL("Axis (mirror and array)", "Ось (зеркало и массив)"))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                for ((i, ax) in listOf("X", "Y", "Z").withIndex()) MeshBtn(ax, Modifier.weight(1f), selected = modAxis == i) { modAxis = i }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                MeshBtn(uiL("Mirror", "Зеркало"), Modifier.weight(1f)) { addMod(MeshMod("mirror", axis = modAxis)) }
                                MeshBtn(uiL("Array", "Массив"), Modifier.weight(1f)) {
                                    val off = FloatArray(3)
                                    off[modAxis] = step
                                    addMod(MeshMod("array", count = arrayCount, offset = off))
                                }
                                MeshBtn(uiL("Solidify", "Толщина"), Modifier.weight(1f)) { addMod(MeshMod("solidify", thickness = step)) }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                MeshBtn(uiL("Subdivide", "Деление"), Modifier.weight(1f)) { addMod(MeshMod("subdivide", levels = 1, smooth = false)) }
                                MeshBtn(uiL("Smooth", "Сглажено"), Modifier.weight(1f)) { addMod(MeshMod("subdivide", levels = 1, smooth = true)) }
                                MeshBtn(uiL("Smooth 2", "Сглажено 2"), Modifier.weight(1f)) { addMod(MeshMod("subdivide", levels = 2, smooth = true)) }
                            }
                            MeshLabel(uiL("Camo (a camouflage picture over the whole part; the size is how many units one tile covers)", "Камуфляж (картинка на всей детали; размер задаёт, сколько единиц занимает один квадрат)"))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                for (cs2 in CAMO_SIZES) MeshBtn(cs2.toString(), Modifier.weight(1f), selected = camoSize == cs2) { camoSize = cs2 }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                for ((pname, pcolors) in MeshMods.PRESETS) MeshBtn(pname, Modifier.weight(1f)) { addMod(MeshMod("camo", colors = pcolors, size = camoSize, seed = camoSeed)) }
                                MeshBtn(uiL("New pattern", "Другой узор"), Modifier.weight(1.3f)) {
                                    camoSeed += 1
                                    val old = apMods.firstOrNull { it.type == "camo" }
                                    if (old != null) addMod(MeshMod("camo", colors = old.colors, size = old.size, seed = camoSeed))
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                MeshBtn(uiL("Remove last", "Убрать последний"), Modifier.weight(1f), enabled = apMods.isNotEmpty()) { change(true) { MeshMods.remove(it, ap) } }
                                MeshBtn(uiL("Clear", "Очистить"), Modifier.weight(1f), enabled = apMods.isNotEmpty()) { change(true) { MeshMods.clear(it, ap) } }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                MeshBtn(uiL("Apply this part", "Применить деталь"), Modifier.weight(1f), enabled = apMods.any { it.isGeometry }) { change { MeshMods.apply(it, ap) } }
                                MeshBtn(uiL("Apply all", "Применить все"), Modifier.weight(1f), enabled = state.mesh.parts.any { p -> p.mods.any { it.isGeometry } }) { change { MeshMods.apply(it, null) } }
                            }
                            MeshLabel(uiL("Colour (new shapes use it; a tap paints the picked faces)", "Цвет (новые фигуры берут его; нажатие красит выбранные грани)"))
                            for (rowColors in PALETTE.chunked(6)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    for (c in rowColors) {
                                        Box(
                                            Modifier.weight(1f).height(30.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFF000000.toInt() or c))
                                                .border(if (c == color) 3.dp else 1.dp, if (c == color) cs.primary else Color(0x55000000), RoundedCornerShape(4.dp))
                                                .clickable { color = c; if (any) change { MeshOps.paint(it, c) } }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (wide) {
                        Row(Modifier.fillMaxSize()) {
                            viewport(Modifier.weight(1f).fillMaxHeight())
                            tools(Modifier.width(250.dp).fillMaxHeight())
                        }
                    } else {
                        Column(Modifier.fillMaxSize()) {
                            viewport(Modifier.weight(1f).fillMaxWidth())
                            tools(Modifier.fillMaxWidth().height(250.dp))
                        }
                    }
                }
            }
        }

        if (saving) {
            var nameText by remember { mutableStateOf(name.ifEmpty { "mesh1" }) }
            var addToScene by remember { mutableStateOf(true) }
            AlertDialog(
                onDismissRequest = { saving = false },
                title = { Text(uiL("Save the mesh", "Сохранить сетку")) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(nameText, { nameText = it }, singleLine = true, label = { Text(uiL("Name", "Имя")) })
                        Text(
                            "models/${MeshJson.safeStem(nameText)}.glb + models/${MeshJson.safeStem(nameText)}${MeshJson.SUFFIX}",
                            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                        )
                        Row(Modifier.clickable { addToScene = !addToScene }, verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(addToScene, { addToScene = it })
                            Text(uiL("Put it in the scene (only a new model)", "Поставить в сцену (только новую модель)"), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { saving = false; save(nameText, addToScene) }) { Text(uiL("Save", "Сохранить")) } },
                dismissButton = { TextButton(onClick = { saving = false }) { Text(uiL("Cancel", "Отмена")) } }
            )
        }
        if (namingPart) {
            var partText by remember { mutableStateOf(MeshOps.freePartName(state.mesh, "part")) }
            AlertDialog(
                onDismissRequest = { namingPart = false },
                title = { Text(uiL("New part from the picked faces", "Новая деталь из выбранных граней")) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(partText, { partText = it }, singleLine = true, label = { Text(uiL("Name", "Имя")) })
                        Text(
                            uiL("Its pivot goes to the middle of the faces. Move it with the Pivot buttons.", "Ось встанет в центр граней. Её можно передвинуть кнопками Ось."),
                            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        namingPart = false
                        val before = state.mesh.parts.size
                        change { MeshOps.addPart(it, partText) }
                        if (state.mesh.parts.size > before) activePart = state.mesh.parts.size - 1
                    }) { Text(uiL("Make", "Создать")) }
                },
                dismissButton = { TextButton(onClick = { namingPart = false }) { Text(uiL("Cancel", "Отмена")) } }
            )
        }
        if (namingClip) {
            var clipText by remember { mutableStateOf(MeshAnim.freeName(clips, "walk")) }
            AlertDialog(
                onDismissRequest = { namingClip = false },
                title = { Text(uiL("New clip", "Новый клип")) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(clipText, { clipText = it }, singleLine = true, label = { Text(uiL("Name", "Имя")) })
                        Text(
                            uiL("A clip starts 1 second long and loops. Set its length, then key the parts.", "Клип начинается с 1 секунды и повторяется. Задайте длину и расставьте ключи деталям."),
                            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        namingClip = false
                        val made = MeshAnim.freeName(clips, clipText)
                        clips = clips + MeshClip(made, 1f, true, emptyList())
                        clipIdx = clips.size - 1
                        animTime = 0f
                        playing = false
                        dirty = true
                    }) { Text(uiL("Make", "Создать")) }
                },
                dismissButton = { TextButton(onClick = { namingClip = false }) { Text(uiL("Cancel", "Отмена")) } }
            )
        }
        if (confirmClose) {
            AlertDialog(
                onDismissRequest = { confirmClose = false },
                title = { Text(uiL("Close without saving?", "Закрыть без сохранения?")) },
                text = { Text(uiL("The changes to this mesh are not saved.", "Изменения этой сетки не сохранены.")) },
                confirmButton = { TextButton(onClick = { confirmClose = false; onClose() }) { Text(uiL("Close", "Закрыть")) } },
                dismissButton = { TextButton(onClick = { confirmClose = false }) { Text(uiL("Keep editing", "Продолжить")) } }
            )
        }
    }
}
