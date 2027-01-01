package com.expressive.keyboard

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import kotlin.math.max
import kotlin.math.roundToInt

// ============================================================================
// СЛОЙ МОДОВ ПОВЕРХ КЛАВИАТУРЫ
// Скрипт рисует фигуры, пиксель-арт, текст и картинки поверх клавиш (kb.overlay), знает, где какая
// клавиша (kb.keys), может «нажать» клавишу (kb.pressKey) и анимироваться покадрово (событие "frame").
// Слой не перехватывает касания — печатать он не мешает.
// ============================================================================

/**
 * Положение [child] в координатах этого слоя — или null, если один из них уже не на экране или они из разных
 * окон. Окно клавиатуры Android пересоздаёт (поворот, смена темы), и на мгновение старые и новые клавиши
 * живут одновременно: localPositionOf между ними бросает «layouts are not part of the same hierarchy».
 */
internal fun LayoutCoordinates.safePositionOf(child: LayoutCoordinates): Offset? {
    if (!isAttached || !child.isAttached) return null
    return try {
        localPositionOf(child, Offset.Zero)
    } catch (_: RuntimeException) {
        null
    }
}

/** Клавиша на экране: модель, подпись и место; pulse() проигрывает анимацию нажатия. */
class KeyHandle(val key: KeyModel, val label: String, val holder: CoordsHolder, val pulse: () -> Unit)

/** Где сейчас клавиатура и её клавиши — для API модов. Заполняется из композиции. */
object KeyboardGeometry {
    @Volatile var layer: CoordsHolder? = null
    @Volatile var density: Density? = null
    @Volatile var actions: KeyboardActions? = null
    @Volatile var palette: KeyPalette? = null
    val keys = ArrayList<KeyHandle>()

    fun register(h: KeyHandle) = synchronized(keys) { keys += h }
    fun unregister(h: KeyHandle) = synchronized(keys) { keys.remove(h) }

    /** Прямоугольник клавиши в dp относительно клавиатуры. */
    fun rectOf(h: KeyHandle): Rect? {
        val k = h.holder.coords ?: return null
        val l = layer?.coords ?: return null
        val d = density?.density ?: return null
        val p = l.safePositionOf(k) ?: return null
        return Rect(p.x / d, p.y / d, (p.x + k.size.width) / d, (p.y + k.size.height) / d)
    }

    fun size(): Size? {
        val l = layer?.coords?.takeIf { it.isAttached } ?: return null
        val d = density?.density ?: return null
        return Size(l.size.width / d, l.size.height / d)
    }

    fun snapshot(): List<KeyHandle> = synchronized(keys) { keys.toList() }

    /** Клавиши, которые сейчас на экране: без старых, оставшихся от прошлого окна или уходящей панели. */
    fun visible(): List<Pair<KeyHandle, Rect>> = snapshot().mapNotNull { h -> rectOf(h)?.let { h to it } }

    /** Подпись клавиши для модов: буква или имя служебной клавиши. */
    fun nameOf(h: KeyHandle): String = nameOf(h.key, h.label)

    fun nameOf(key: KeyModel, label: String = key.label): String = when (key.type) {
        KeyType.CHARACTER -> label
        KeyType.SHIFT -> "shift"
        KeyType.BACKSPACE -> "backspace"
        KeyType.MODE_SYMBOLS -> "symbols"
        KeyType.SYMBOLS_PAGE -> "page"
        KeyType.GLOBE -> "globe"
        KeyType.STICKERS -> "emoji"
        KeyType.SPACE -> "space"
        KeyType.ENTER -> "enter"
        KeyType.SPACER -> ""
    }

    /** Буквенная клавиша, ближайшая к точке p (px в координатах клавиатуры), — не дальше ширины клавиши от центра. */
    fun charKeyNear(p: Offset): KeyHandle? {
        val l = layer?.coords ?: return null
        var best: KeyHandle? = null
        var bestD = Float.MAX_VALUE
        for (h in snapshot()) {
            if (h.key.type != KeyType.CHARACTER) continue
            val k = h.holder.coords ?: continue
            val pos = l.safePositionOf(k) ?: continue
            val dx = (p.x - (pos.x + k.size.width / 2f)) / k.size.width.coerceAtLeast(1)
            val dy = (p.y - (pos.y + k.size.height / 2f)) / k.size.height.coerceAtLeast(1)
            val d = dx * dx + dy * dy
            if (d < bestD) {
                bestD = d
                best = h
            }
        }
        return best?.takeIf { bestD < 1f }
    }

    fun find(name: String): KeyHandle? {
        val all = visible().map { it.first }
        return all.firstOrNull { nameOf(it) == name } ?: all.firstOrNull { nameOf(it).equals(name, ignoreCase = true) }
    }
}

@Immutable
sealed interface OverlayItem {
    val alpha: Float
    val rotation: Float

    data class Shape(
        val kind: String, val x: Float, val y: Float, val w: Float, val h: Float, val color: Color,
        val radius: Float, val stroke: Float, override val alpha: Float, override val rotation: Float
    ) : OverlayItem

    data class Line(
        val points: List<Offset>, val color: Color, val width: Float, val closed: Boolean, val fill: Boolean,
        override val alpha: Float, override val rotation: Float
    ) : OverlayItem

    data class Label(
        val x: Float, val y: Float, val text: String, val size: Float, val color: Color, val bold: Boolean,
        val center: Boolean, override val alpha: Float, override val rotation: Float
    ) : OverlayItem

    /** Пиксель-арт: строки символов, каждый символ — цвет из palette, пробел и «.» — пусто. */
    data class Pixels(
        val x: Float, val y: Float, val scale: Float, val rows: List<String>, val colors: Map<Char, Color>,
        val flipX: Boolean, override val alpha: Float, override val rotation: Float
    ) : OverlayItem

    data class Picture(
        val x: Float, val y: Float, val w: Float, val h: Float, val image: ImageBitmap, val flipX: Boolean,
        override val alpha: Float, override val rotation: Float
    ) : OverlayItem

    /** Шейдер AGSL (Android 13+): w и h 0 — вся область рисования. */
    data class Shader(
        val x: Float, val y: Float, val w: Float, val h: Float, val program: ShaderProgram, val uniforms: Map<String, Any?>,
        override val alpha: Float, override val rotation: Float
    ) : OverlayItem

    /** GLSL (OpenGL ES 2.0/3.0, Android 8+): рисует отдельный поток в TextureView. w и h 0 — вся область рисования. */
    data class Gl(
        val x: Float, val y: Float, val w: Float, val h: Float, val frag: String, val vert: String,
        val uniforms: Map<String, Any?>, val mesh: GlMesh?, val scale: Float, val fps: Int,
        val depth: Boolean, val clear: Color, override val alpha: Float, override val rotation: Float,
        /** id слоя: по нему kb.glUniforms(id, {...}) меняет uniform без пересылки всего списка. */
        val id: String? = null,
        val pluginId: String = "",
        /** Premultiplied alpha blending (used by { type: "batch" }): overlapping translucent shapes mix instead of replacing each other. */
        val blend: Boolean = false,
        /** Render-to-texture: the shader can read the previous frame as `uniform sampler2D iPrev` (two framebuffers, swapped every frame). */
        val feedback: Boolean = false,
        /** The host may lower the resolution when frames are slow and lower fps/resolution when the phone heats up. false = exactly what the mod asked for. */
        val auto: Boolean = true,
        /** The lowest resolution factor the host governor may use. */
        val minScale: Float = 0.4f,
        /** Images the shader reads as `uniform sampler2D <name>` (see GlTextures): files of the plugin's .zip or data: URIs. */
        val textures: List<GlTexSpec> = emptyList(),
        /** The built-in 3D engine: models, camera, lights and objects drawn after the shader, in the same depth buffer (see Scene3d*.kt). */
        val scene: SceneSpec? = null,
        /** Back-face culling for the layer's mesh: triangles that face away from the camera are not shaded (counter-clockwise = front). */
        val cull: Boolean = false,
        /** Name of a tile set (kb.glTile): the layer draws every tile of the set, each its own mesh, instead of `mesh`. */
        val tiles: String? = null,
        /** 12.3.0 beta 31: ignore the Studio's orbit camera (the floating Game window). */
        val gameCamera: Boolean = false
    ) : OverlayItem {
        val liveKey: String? get() = id?.let { GlSupport.liveKey(pluginId, it) }
    }

    /**
     * A set of elements sent once with kb.defineGroup(key, items) and drawn by reference. x, y, scale and rotation move the whole
     * set; world: true also applies the camera of kb.panZoom() / kb.view(). Elements of type gl and batch inside a group are not drawn.
     */
    data class Group(
        val key: String, val x: Float, val y: Float, val scale: Float, val world: Boolean,
        override val alpha: Float, override val rotation: Float,
        val pluginId: String = ""
    ) : OverlayItem

    companion object {
        private fun f(o: Map<*, *>, k: String, def: Float) = (o[k] as? Number)?.toFloat()?.takeIf { !it.isNaN() } ?: def
        private fun color(o: Map<*, *>, k: String, def: Color) =
            PluginParser.parseColor(o[k]?.toString())?.let { Color(it) } ?: def

        /** Элемент из скрипта; координаты и размеры — в dp от левого верхнего угла клавиатуры. */
        fun parse(v: Any?): OverlayItem? {
            val o = v as? Map<*, *> ?: return null
            val alpha = f(o, "alpha", 1f).coerceIn(0f, 1f)
            val rot = f(o, "rotation", 0f)
            val x = f(o, "x", 0f)
            val y = f(o, "y", 0f)
            return when (val type = o["type"]?.toString() ?: "rect") {
                "rect", "circle", "oval" -> Shape(
                    type, x, y, f(o, "w", f(o, "r", 10f) * 2), f(o, "h", f(o, "w", f(o, "r", 10f) * 2)),
                    color(o, "color", Color.White), f(o, "radius", 0f), f(o, "stroke", 0f), alpha, rot
                )
                "line", "path" -> {
                    val pts = (o["points"] as? List<*>)?.mapNotNull { p ->
                        when (p) {
                            is List<*> -> Offset((p.getOrNull(0) as? Number)?.toFloat() ?: 0f, (p.getOrNull(1) as? Number)?.toFloat() ?: 0f)
                            is Map<*, *> -> Offset(f(p, "x", 0f), f(p, "y", 0f))
                            else -> null
                        }
                    }?.take(2000) ?: listOf(Offset(x, y), Offset(f(o, "x2", x), f(o, "y2", y)))
                    Line(pts, color(o, "color", Color.White), f(o, "width", 2f), o["closed"] == true, o["fill"] == true, alpha, rot)
                }
                "text" -> Label(
                    x, y, o["text"]?.toString().orEmpty().take(500), f(o, "size", 14f).coerceIn(4f, 96f),
                    color(o, "color", Color.White), o["bold"] == true, o["center"] == true, alpha, rot
                )
                "pixels" -> {
                    val rows = (o["rows"] as? List<*>)?.map { it.toString().take(128) }?.take(128) ?: return null
                    val colors = HashMap<Char, Color>()
                    (o["palette"] as? Map<*, *>)?.forEach { (k, c) ->
                        val ch = k.toString().firstOrNull() ?: return@forEach
                        PluginParser.parseColor(c?.toString())?.let { colors[ch] = Color(it) }
                    }
                    Pixels(x, y, f(o, "scale", 3f).coerceIn(0.5f, 40f), rows, colors, o["flipX"] == true, alpha, rot)
                }
                "image" -> {
                    val img = IconStore.decodeDataUri(o["src"]?.toString().orEmpty()) ?: return null
                    Picture(x, y, f(o, "w", 32f), f(o, "h", f(o, "w", 32f)), img, o["flipX"] == true, alpha, rot)
                }
                "shader" -> {
                    val prog = ModShaders.program(o["src"]?.toString().orEmpty()) ?: return null
                    val uniforms = (o["uniforms"] as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value } ?: emptyMap()
                    Shader(x, y, f(o, "w", 0f), f(o, "h", 0f), prog, uniforms, alpha, rot)
                }
                "gl" -> {
                    val scene = SceneParser.parse(o["scene"])
                    // a layer with a scene needs no shader: without one it draws no background
                    val frag = o["frag"]?.toString().orEmpty().ifBlank { if (scene != null) SceneHost.BACKGROUND_FRAG else "" }
                    if (frag.isBlank() || frag.length > GlSupport.MAX_SRC) return null
                    val vert = o["vert"]?.toString().orEmpty().take(GlSupport.MAX_SRC)
                    val uniforms = (o["uniforms"] as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value } ?: emptyMap()
                    Gl(
                        x, y, f(o, "w", 0f), f(o, "h", 0f), frag, vert, uniforms, GlMesh.parse(o["mesh"]),
                        f(o, "scale", 1f).coerceIn(0.1f, 1f), f(o, "fps", 30f).toInt().coerceIn(1, 60),
                        // a scene needs the depth buffer (objects hide behind what the shader draws), unless the mod says depth: false
                        if (scene != null) o["depth"] != false else o["depth"] == true, color(o, "clear", Color.Transparent), alpha, rot,
                        o["id"]?.toString()?.take(64),
                        feedback = o["feedback"] == true,
                        auto = o["autoQuality"] != false,
                        minScale = f(o, "minScale", 0.4f).coerceIn(0.1f, 1f),
                        textures = GlTextures.parse(o["textures"]),
                        scene = scene,
                        cull = o["cull"] == true,
                        tiles = o["tiles"]?.toString()?.let { TileSets.cleanId(it) }
                    )
                }
                "batch" -> GlBatch.parse(o, x, y, f(o, "w", 0f), f(o, "h", 0f), alpha, rot)
                "group" -> {
                    val key = o["key"]?.toString()?.take(64)?.takeIf { it.isNotBlank() } ?: return null
                    Group(key, x, y, f(o, "scale", 1f).coerceIn(0.001f, 1000f), o["world"] == true, alpha, rot)
                }
                else -> null
            }
        }
    }
}

private fun DrawScope.withItem(it: OverlayItem, pivot: Offset, block: DrawScope.() -> Unit) {
    if (it.rotation != 0f) rotate(it.rotation, pivot) { block() } else block()
}

@Composable
internal fun BoxScope.ScriptOverlayLayer() {
    val items = ScriptHost.overlayItems
    val capture = ScriptHost.touchCapture
    // зона перехвата {x, y, w, h} в dp; null — вся клавиатура. Вне зоны касания достаются клавишам.
    val zone = ScriptHost.touchZone
    val exit = ScriptHost.touchExit
    ModParticleLayer(overlay = true)
    if (items.isEmpty() && !capture) return
    val measurer = rememberTextMeasurer(cacheSize = 256)
    val path = remember { Path() }
    val zx = zone?.get(0) ?: 0f
    val zy = zone?.get(1) ?: 0f
    // мод попросил касания (kb.captureTouches): слой ловит их вместо клавиш — для игр и рисования
    val touch = if (capture) Modifier.pointerInput(zone) {
        awaitPointerEventScope {
            val gesture = ViewGesture()
            while (true) {
                val ev = awaitPointerEvent()
                val d = density
                // kb.panZoom: the keyboard keeps pinch (and, in "any" mode, drag) gestures for the camera and tells the script "cancel"
                if (ScriptView.enabled && !gesture.onEvent(ev.changes, d, zx, zy) { p, id -> ScriptHost.touch("cancel", p.x, p.y, id) }) {
                    ev.changes.forEach { it.consume() }
                    continue
                }
                for (c in ev.changes) {
                    val type = when {
                        c.pressed && !c.previousPressed -> "down"
                        !c.pressed && c.previousPressed -> "up"
                        c.pressed -> "move"
                        else -> continue
                    }
                    // координаты всегда от угла клавиатуры, даже когда ловит только зона
                    ScriptHost.touch(type, c.position.x / d + zx, c.position.y / d + zy, c.id.value.toInt())
                    c.consume()
                }
            }
        }
    } else Modifier
    GlItems(items)
    Canvas(Modifier.matchParentSize().then(if (zone == null) touch else Modifier)) { drawOverlayItems(items, measurer, path) }
    if (capture && zone != null) {
        Box(Modifier.offset(zone[0].dp, zone[1].dp).size(zone[2].dp, zone[3].dp).then(touch))
    }
    // выход всегда есть: клавиши под слоем мода не нажимаются, а мод может и не убрать перехват сам.
    // Угол выбирает мод (kb.captureTouches(true, { exit })), чтобы ✕ не лежал на его кнопках.
    if (capture && !BuildConfig.PLAYER) {
        val corner = when (exit) {
            "topStart" -> Alignment.TopStart
            "bottomEnd" -> Alignment.BottomEnd
            "bottomStart" -> Alignment.BottomStart
            else -> Alignment.TopEnd
        }
        Box(
            Modifier.align(corner).padding(6.dp).size(34.dp).clip(CircleShape).background(Color(0x99000000))
                .clickable { ScriptHost.releaseTouches() },
            contentAlignment = Alignment.Center
        ) { Text("✕", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
    }
}

/** Слой мода под клавишами (kb.background): рисуется после фона клавиатуры, но до клавиш. */
@Composable
internal fun BoxScope.ScriptBackgroundLayer() {
    val items = ScriptHost.backgroundItems
    ModParticleLayer(overlay = false)
    if (items.isEmpty()) return
    val measurer = rememberTextMeasurer(cacheSize = 256)
    val path = remember { Path() }
    GlItems(items)
    Canvas(Modifier.matchParentSize()) { drawOverlayItems(items, measurer, path) }
}

/** Элементы kb.overlay (и холста на панели мода): координаты — в dp от угла области рисования. */
internal fun DrawScope.drawOverlayItems(items: List<OverlayItem>, measurer: TextMeasurer, path: Path, depth: Int = 0) {
        val d = density
        for (it in items) {
            when (it) {
                is OverlayItem.Shape -> {
                    val tl = Offset(it.x * d, it.y * d)
                    val sz = Size(it.w * d, it.h * d)
                    val c = it.color.copy(alpha = it.color.alpha * it.alpha)
                    val style = if (it.stroke > 0f) Stroke(it.stroke * d) else androidx.compose.ui.graphics.drawscope.Fill
                    withItem(it, tl + Offset(sz.width / 2f, sz.height / 2f)) {
                        when (it.kind) {
                            "circle", "oval" -> drawOval(c, tl, sz, style = style)
                            else -> drawRoundRect(c, tl, sz, CornerRadius(it.radius * d, it.radius * d), style = style)
                        }
                    }
                }
                is OverlayItem.Line -> {
                    if (it.points.size < 2) continue
                    path.reset()
                    path.moveTo(it.points[0].x * d, it.points[0].y * d)
                    for (i in 1 until it.points.size) path.lineTo(it.points[i].x * d, it.points[i].y * d)
                    if (it.closed || it.fill) path.close()
                    val c = it.color.copy(alpha = it.color.alpha * it.alpha)
                    val first = Offset(it.points[0].x * d, it.points[0].y * d)
                    withItem(it, first) {
                        if (it.fill) drawPath(path, c)
                        else drawPath(path, c, style = Stroke(it.width * d, cap = StrokeCap.Round))
                    }
                }
                is OverlayItem.Label -> {
                    val lay = measurer.measure(
                        AnnotatedString(it.text),
                        TextStyle(fontSize = it.size.sp, fontWeight = if (it.bold) FontWeight.Bold else FontWeight.Normal)
                    )
                    val at = Offset(it.x * d - if (it.center) lay.size.width / 2f else 0f, it.y * d - if (it.center) lay.size.height / 2f else 0f)
                    withItem(it, Offset(it.x * d, it.y * d)) {
                        drawText(lay, color = it.color, topLeft = at, alpha = it.alpha)
                    }
                }
                is OverlayItem.Pixels -> {
                    val px = it.scale * d
                    val w = it.rows.maxOf { r -> r.length } * px
                    val h = it.rows.size * px
                    val tl = Offset(it.x * d, it.y * d)
                    withItem(it, tl + Offset(w / 2f, h / 2f)) {
                        it.rows.forEachIndexed { ry, row ->
                            row.forEachIndexed { rx, ch ->
                                val c = it.colors[ch] ?: return@forEachIndexed
                                val cx = if (it.flipX) row.length - 1 - rx else rx
                                // +0.5 px: соседние пиксели без щелей
                                drawRect(c.copy(alpha = c.alpha * it.alpha), tl + Offset(cx * px, ry * px), Size(px + 0.5f, px + 0.5f))
                            }
                        }
                    }
                }
                is OverlayItem.Shader -> withItem(it, Offset((it.x + it.w / 2f) * d, (it.y + it.h / 2f) * d)) { drawShaderItem(it) }
                // GL рисует собственный TextureView (см. GlItems), на холсте ему делать нечего
                is OverlayItem.Gl -> Unit
                is OverlayItem.Group -> drawGroup(it, measurer, path, depth)
                is OverlayItem.Picture -> {
                    val tl = Offset(it.x * d, it.y * d)
                    val w = (it.w * d).roundToInt()
                    val h = (it.h * d).roundToInt()
                    withItem(it, tl + Offset(w / 2f, h / 2f)) {
                        val draw: DrawScope.() -> Unit = {
                            drawImage(
                                it.image, dstOffset = IntOffset(tl.x.roundToInt(), tl.y.roundToInt()), dstSize = IntSize(max(1, w), max(1, h)),
                                alpha = it.alpha
                            )
                        }
                        if (it.flipX) scale(-1f, 1f, tl + Offset(w / 2f, h / 2f)) { draw() } else draw()
                    }
                }
            }
        }
}

/** A retained group (kb.defineGroup): the stored elements drawn under the group's own transform and, for world groups, the camera. */
private fun DrawScope.drawGroup(g: OverlayItem.Group, measurer: TextMeasurer, path: Path, depth: Int) {
    if (depth >= 4) return
    // reading the version makes this drawing run again when the group is redefined; the camera values are read below for the same reason
    if (OverlayGroups.version < 0) return
    val items = OverlayGroups.get(g.pluginId, g.key) ?: return
    if (items.isEmpty()) return
    val d = density
    val world = g.world
    val panX = if (world) ScriptView.panX else 0f
    val panY = if (world) ScriptView.panY else 0f
    val zoom = if (world) ScriptView.zoom else 1f
    val layer = g.alpha < 0.999f
    if (layer) {
        val paint = androidx.compose.ui.graphics.Paint()
        paint.alpha = g.alpha
        drawContext.canvas.saveLayer(Rect(Offset.Zero, size), paint)
    }
    withTransform({
        if (world) {
            translate(panX * d, panY * d)
            scale(zoom, zoom, Offset.Zero)
        }
        translate(g.x * d, g.y * d)
        if (g.rotation != 0f) rotate(g.rotation, Offset.Zero)
        if (g.scale != 1f) scale(g.scale, g.scale, Offset.Zero)
    }) {
        drawOverlayItems(items, measurer, path, depth + 1)
    }
    if (layer) drawContext.canvas.restore()
}

/**
 * Покадровое событие "frame" для модов: до 60 раз в секунду (раньше — 30, и анимации модов выглядели рваными),
 * пока клавиатура на экране и есть подписчики. Тяжёлый скрипт (кадр дольше 6 мс в среднем) сам переводится на 30,
 * чтобы набор не тормозил.
 */
@Composable
internal fun ScriptFrameTicker() {
    val active = ScriptHost.wantsFrames
    if (!active) return
    LaunchedEffect(Unit) {
        var last = withFrameMillis { it }
        var costMs = 0f
        var restUntil = 0L
        // 12.2.0 beta 81: the step it used last (PerfTicks.nextStep needs it so a step is left only with a margin)
        var lastStep = 15L
        // 12.2.0 beta 31: the tick recorder (PerfTicks) reads the allocation counter once a second
        if (PerfTicks.alloc == null) PerfTicks.alloc = { PerfEnv.allocBytes() }
        while (true) {
            val now = withFrameMillis { it }
            val dt = now - last
            // кадр скрипта дорогой: 30 кадров/с, а если очень дорогой — 15, чтобы набор и настройки не стояли
            // (12.2.0 beta 31: PerfTicks mirrors these two limits, 14 ms and 6 ms, and the steps 66, 32 and 15; change both together)
            // 12.2.0 beta 81: the choice lives in PerfTicks.nextStep (a margin when going back up; a higher line on the game screen, where nobody types)
            // 12.2.0 beta 100: on the game screen nobody types, so the script is not slowed down there: full rate and no rest
            // after a slow tick. Each tick still waits for a screen frame, so touches are handled between ticks.
            val game = ScriptHost.screenInActivity
            val step = if (game) 15L else PerfTicks.nextStep(lastStep, costMs, false)
            if (game) restUntil = 0L
            lastStep = step
            if (dt >= step && now >= restUntil) {
                // how long the rest after the tick before held this one back beyond the step (for PerfTicks)
                val heldMs = (restUntil - (last + step)).coerceAtLeast(0L).coerceAtMost(dt)
                last = now
                val t0 = android.os.SystemClock.uptimeMillis()
                PerfTicks.begin()
                val tickNs0 = System.nanoTime()
                ScriptHost.frame(dt.coerceAtMost(250L))
                PerfTicks.tick(dt, step, System.nanoTime() - tickNs0, costMs.toDouble(), heldMs)
                val cost = android.os.SystemClock.uptimeMillis() - t0
                costMs = costMs * 0.9f + cost * 0.1f
                // 12.1.0: one frame over the soft budget is followed by a rest as long as twice the frame, so touch and typing get the main thread
                if (!game && cost > ScriptHost.FRAME_SOFT_MS && BetaPrefs.frameBudget) restUntil = now + cost * 2
            }
        }
    }
}
