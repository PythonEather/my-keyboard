package com.expressive.keyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Height
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Opacity
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.RoundedCorner
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// ============================================================================
// 12.1.0 alpha 10: THE TOP BAR
// A row of fixed height above the toolbar. The paste offer shows inside it, so the keyboard window never changes height (no
// resizing, no flicker). The row can be left plain (the old way), show the user's picture, or show a slow animated theme.
// Everything here is optional: mode PLAIN (the default) draws nothing of it.
// ============================================================================

internal object TopBarMode {
    const val PLAIN = "PLAIN"
    const val IMAGE = "IMAGE"
    const val THEME = "THEME"
}

/** The picture of the bar, copied into the app's own storage and scaled, so it still works when the original is deleted. */
internal object TopBarImage {
    private const val FILE = "top_bar.jpg"
    private const val MAX_EDGE = 1080

    private fun file(context: Context) = File(context.filesDir, FILE)

    fun import(context: Context, uri: Uri): Boolean = runCatching {
        val bmp: Bitmap = if (Build.VERSION.SDK_INT >= 28) {
            android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
                val edge = maxOf(info.size.width, info.size.height)
                if (edge > MAX_EDGE) decoder.setTargetSize(
                    (info.size.width * (MAX_EDGE.toFloat() / edge)).toInt().coerceAtLeast(1),
                    (info.size.height * (MAX_EDGE.toFloat() / edge)).toInt().coerceAtLeast(1)
                )
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
            if (maxSide <= 0) return false
            var sample = 1
            while (maxSide / (sample * 2) >= MAX_EDGE) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return false
        }
        val target = android.util.AtomicFile(file(context))
        try {
            val stream = target.startWrite()
            try {
                check(bmp.compress(Bitmap.CompressFormat.JPEG, 85, stream))
                target.finishWrite(stream)
            } catch (error: Exception) {
                target.failWrite(stream)
                throw error
            }
        } finally {
            bmp.recycle()
        }
        true
    }.getOrDefault(false)

    fun remove(context: Context) {
        file(context).delete()
    }

    fun exists(context: Context) = file(context).exists()

    fun load(context: Context): ImageBitmap? = runCatching {
        val f = file(context)
        if (!f.exists()) return null
        BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap()
    }.getOrNull()
}

/**
 * The animated themes: small GLSL ES 1.00 fragment shaders drawn by the same GL layer engine that plugins use. They run at a low
 * frame rate and at half resolution, and the host governor lowers both further when frames are slow or the phone is hot.
 * Colours are premultiplied by the rounded-corner mask, so the bar keeps its shape.
 */
internal object TopBarThemes {
    val all: List<Pair<String, String>> = listOf(
        "aurora" to "Северное сияние",
        "embers" to "Угли",
        "night" to "Звёздное небо",
        "waves" to "Волны",
        "fire" to "Огонь дракона"
    )

    private const val HEAD = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
varying vec2 vUv;
uniform float iTime;
uniform vec3 iResolution;
uniform vec4 uAccent;
uniform float uR;
uniform float uRt;
float hash(vec2 p) { return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453); }
float noise(vec2 p) {
  vec2 i = floor(p);
  vec2 f = fract(p);
  f = f * f * (3.0 - 2.0 * f);
  return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x), mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), f.x), f.y);
}
float fbm(vec2 p) {
  float v = 0.0;
  float a = 0.5;
  for (int i = 0; i < 3; i++) { v += a * noise(p); p *= 2.0; a *= 0.5; }
  return v;
}
float cornerMask(vec2 uv) {
  vec2 s = iResolution.xy;
  vec2 p = (uv - 0.5) * s;
  float r = (p.y > 0.0) ? uRt * s.y : uR * s.y;
  r = min(r, min(s.x, s.y) * 0.5);
  vec2 b = s * 0.5 - vec2(r);
  vec2 d = abs(p) - b;
  float sd = length(max(d, vec2(0.0))) + min(max(d.x, d.y), 0.0) - r;
  return clamp(0.5 - sd, 0.0, 1.0);
}
"""

    private const val AURORA = """
void main() {
  vec2 uv = vUv;
  float t = mod(iTime, 1000.0) * 0.3;
  float a = iResolution.x / iResolution.y;
  float w1 = 0.5 + 0.5 * sin(uv.x * a * 2.0 + t * 2.0 + sin(uv.y * 3.0 + t));
  float w2 = 0.5 + 0.5 * sin(uv.x * a * 3.5 - t * 1.6 + cos(uv.y * 4.0 - t));
  vec3 base = mix(vec3(0.03, 0.05, 0.12), uAccent.rgb * 0.5, uv.y);
  vec3 col = base + vec3(0.10, 0.85, 0.60) * w1 * 0.40 * (1.0 - uv.y * 0.5) + uAccent.rgb * w2 * 0.40 * uv.y;
  float m = cornerMask(uv);
  gl_FragColor = vec4(col * m, m);
}
"""

    private const val EMBERS = """
void main() {
  vec2 uv = vUv;
  float t = mod(iTime, 1000.0);
  float a = iResolution.x / iResolution.y;
  vec3 col = mix(vec3(0.30, 0.06, 0.02), vec3(0.06, 0.01, 0.02), uv.y);
  for (int i = 0; i < 12; i++) {
    float fi = float(i);
    float sp = 0.12 + 0.16 * hash(vec2(fi, 1.0));
    float px = hash(vec2(fi, 2.0)) * a;
    float py = fract(t * sp + hash(vec2(fi, 3.0)));
    float wob = 0.05 * sin(t * 2.0 + fi * 5.0);
    vec2 d = vec2(uv.x * a - px - wob, uv.y - py);
    float g = exp(-dot(d, d) * 500.0);
    col += vec3(1.0, 0.55, 0.15) * g * (1.0 - py) * 0.9;
  }
  float m = cornerMask(uv);
  gl_FragColor = vec4(col * m, m);
}
"""

    private const val NIGHT = """
void main() {
  vec2 uv = vUv;
  float t = mod(iTime, 1000.0);
  float a = iResolution.x / iResolution.y;
  vec3 col = mix(vec3(0.10, 0.05, 0.22), vec3(0.01, 0.02, 0.08), uv.y * 0.7);
  col += uAccent.rgb * 0.12 * (1.0 - uv.y);
  vec2 g = vec2(uv.x * a * 8.0, uv.y * 5.0);
  vec2 id = floor(g);
  vec2 f = fract(g) - 0.5;
  float h = hash(id);
  float tw = 0.5 + 0.5 * sin(t * 2.5 + h * 40.0);
  col += vec3(1.0, 0.97, 0.9) * step(0.88, h) * exp(-dot(f, f) * 60.0) * tw;
  float k = fract(t * 0.15);
  float kk = k / 0.4;
  vec2 head = vec2(mix(-0.1 * a, 1.1 * a, kk), 1.1 - 0.9 * kk);
  vec2 dir = normalize(vec2(1.0, -0.6));
  vec2 p = vec2(uv.x * a, uv.y) - head;
  float along = dot(p, -dir);
  float across = length(p + dir * along);
  float trail = step(0.0, along) * exp(-along * 6.0) * exp(-across * across * 3000.0) * step(k, 0.4);
  col += vec3(1.0) * trail;
  float m = cornerMask(uv);
  gl_FragColor = vec4(col * m, m);
}
"""

    private const val WAVES = """
void main() {
  vec2 uv = vUv;
  float t = mod(iTime, 1000.0);
  float a = iResolution.x / iResolution.y;
  vec3 col = mix(uAccent.rgb * 0.25 + vec3(0.02, 0.04, 0.08), vec3(0.02, 0.03, 0.07), uv.y);
  for (int i = 0; i < 3; i++) {
    float fi = float(i);
    float y = 0.40 + 0.08 * fi + 0.12 * sin(uv.x * a * (1.6 + 0.5 * fi) + t * (0.7 + 0.25 * fi) + fi * 2.0);
    float fill = smoothstep(y + 0.03, y - 0.03, uv.y);
    vec3 c = mix(uAccent.rgb, vec3(0.55, 0.85, 1.0), fi * 0.3) * (0.55 - 0.12 * fi);
    col = mix(col, c, fill * 0.55);
  }
  float m = cornerMask(uv);
  gl_FragColor = vec4(col * m, m);
}
"""

    private const val FIRE = """
void main() {
  vec2 uv = vUv;
  float t = mod(iTime, 1000.0);
  float a = iResolution.x / iResolution.y;
  float flow = fbm(vec2(uv.x * a * 0.9 - t * 1.4, uv.y * 3.0 + t * 0.2));
  float shape = 1.0 - abs(uv.y - 0.5) * 1.7;
  float reach = smoothstep(0.0, 0.30, uv.x) * (1.0 - 0.55 * uv.x);
  float heat = clamp(flow * shape * reach * 2.4, 0.0, 1.0);
  vec3 col = vec3(0.04, 0.0, 0.0);
  col = mix(col, vec3(0.80, 0.10, 0.02), smoothstep(0.10, 0.50, heat));
  col = mix(col, vec3(1.00, 0.55, 0.10), smoothstep(0.40, 0.75, heat));
  col = mix(col, vec3(1.00, 0.95, 0.70), smoothstep(0.75, 1.00, heat));
  float m = cornerMask(uv);
  gl_FragColor = vec4(col * m, m);
}
"""

    fun frag(id: String): String = HEAD + when (id) {
        "embers" -> EMBERS
        "night" -> NIGHT
        "waves" -> WAVES
        "fire" -> FIRE
        else -> AURORA
    }
}

/** The picture of the bar and a blurred small copy of it (drawn behind the picture when Fit leaves free space). */
private class BarPicture(val image: ImageBitmap, val backdrop: ImageBitmap?)

/**
 * Draws the bar's picture. FILL crops it to the bar, FIT shows all of it (the free space gets the blurred copy, not a flat colour),
 * STRETCH distorts it to the bar. [px] and [py] choose which part shows (-1 = top / left edge, 0 = centre, 1 = bottom / right edge),
 * [zoom] enlarges it.
 */
private fun DrawScope.drawBarPicture(image: ImageBitmap, backdrop: ImageBitmap?, fit: String, px: Float, py: Float, zoom: Float) {
    val aw = size.width
    val ah = size.height
    if (aw <= 0f || ah <= 0f) return
    val sx = aw / image.width
    val sy = ah / image.height
    val w: Float
    val h: Float
    when (fit) {
        "STRETCH" -> { w = aw * zoom; h = ah * zoom }
        "FIT" -> { val s = min(sx, sy) * zoom; w = image.width * s; h = image.height * s }
        else -> { val s = max(sx, sy) * zoom; w = image.width * s; h = image.height * s }
    }
    val left = (aw - w) * (0.5f + px / 2f)
    val top = (ah - h) * (0.5f + py / 2f)
    clipRect(right = aw, bottom = ah) {
        if (backdrop != null && fit == "FIT" && (left > 0.5f || top > 0.5f || left + w < aw - 0.5f || top + h < ah - 0.5f)) {
            val bs = max(aw / backdrop.width, ah / backdrop.height)
            val bw = backdrop.width * bs
            val bh = backdrop.height * bs
            drawImage(
                backdrop,
                dstOffset = IntOffset(((aw - bw) / 2f).roundToInt(), ((ah - bh) / 2f).roundToInt()),
                dstSize = IntSize(bw.roundToInt().coerceAtLeast(1), bh.roundToInt().coerceAtLeast(1)),
                filterQuality = FilterQuality.Low
            )
        }
        drawImage(
            image,
            dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
            dstSize = IntSize(w.roundToInt().coerceAtLeast(1), h.roundToInt().coerceAtLeast(1)),
            filterQuality = FilterQuality.Medium
        )
    }
}

/**
 * 12.1.0 alpha 13: the bar is a backdrop that starts at the top edge of the keyboard, runs from side to side and ends at the bottom
 * of the toolbar row, with rounded bottom corners. The paste offer sits in the first row of it, the toolbar rows lie on top.
 * [sidePad] and [gap] are the keyboard's own padding, which the backdrop reaches over. [extendUp] is false when the edit bar sits above.
 */
@Composable
internal fun TopBarBlock(
    settings: KeyboardSettings, offer: String?, secret: Boolean, actions: KeyboardActions, palette: KeyPalette, font: FontFamily,
    sidePad: androidx.compose.ui.unit.Dp, gap: androidx.compose.ui.unit.Dp, extendUp: Boolean,
    content: @Composable () -> Unit
) {
    val rowH = settings.topBarHeightDp * settings.topBarScale
    val density = androidx.compose.ui.platform.LocalDensity.current
    val side = settings.topBarSideDp
    val up = if (extendUp) settings.topBarTopDp - gap.value else 0f
    Box(Modifier.fillMaxWidth()) {
        TopBarBackdrop(
            settings, palette,
            Modifier.matchParentSize().layout { measurable, c ->
                val sidePx = with(density) { side.dp.roundToPx() }
                val padPx = with(density) { sidePad.roundToPx() }
                val upPx = with(density) { up.dp.roundToPx() }
                val w = (c.maxWidth + 2 * padPx - 2 * sidePx).coerceAtLeast(1)
                val h = (c.maxHeight - upPx).coerceAtLeast(1)
                val placeable = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(w, h))
                layout(c.maxWidth, c.maxHeight) { placeable.place(sidePx - padPx, upPx) }
            }
        )
        androidx.compose.foundation.layout.Column(
            Modifier.fillMaxWidth(), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(gap)
        ) {
            // the paste offer: the row never changes size, the offer fades in and out inside it
            ClipOfferTop(offer, secret, actions, palette, font, reserve = true, slide = true, barHeight = rowH.dp, chipAlpha = settings.topBarOfferAlpha)
            content()
        }
    }
}

/** The picture or the theme of the bar, with its soft colour behind and the thin outline. */
@Composable
private fun TopBarBackdrop(settings: KeyboardSettings, palette: KeyPalette, modifier: Modifier) {
    val context = LocalContext.current
    val bottom = settings.topBarRoundBottomDp
    val top = settings.topBarRoundTopDp
    val shape = RoundedCornerShape(topStart = top.dp, topEnd = top.dp, bottomStart = bottom.dp, bottomEnd = bottom.dp)
    Box(
        modifier.clip(shape).background(palette.accentSoft.copy(alpha = 0.55f))
            // a thin outline, so the bar does not vanish into a light theme
            .border(1.dp, palette.accent.copy(alpha = 0.30f), shape)
    ) {
        when (settings.topBarMode) {
            TopBarMode.IMAGE -> {
                // decoded off the main thread; a new picture has a new stamp. The blurred copy for Fit is made there too (about 160 px)
                val pic by produceState<BarPicture?>(null, settings.topBarStamp) {
                    value = withContext(Dispatchers.IO) {
                        TopBarImage.load(context)?.let { BarPicture(it, runCatching { frostImage(it, 24f) }.getOrNull()) }
                    }
                }
                val shown = pic
                if (shown != null) {
                    val fit = settings.topBarFit
                    val px = settings.topBarPicX
                    val py = settings.topBarPicY
                    val zoom = settings.topBarPicZoom
                    Canvas(Modifier.matchParentSize()) { drawBarPicture(shown.image, shown.backdrop, fit, px, py, zoom) }
                }
            }
            TopBarMode.THEME -> {
                // in battery saver the theme stands still: the soft background colour above stays, no GL layer runs
                if (!PowerState.saver) {
                    val accent = palette.accent
                    val rowH = (settings.topBarHeightDp * settings.topBarScale).coerceAtLeast(1f)
                    // the radii as a share of the bar's height; the bar is about one row plus the toolbar row tall
                    val total = rowH + 52f
                    val roundB = (bottom / total).coerceIn(0f, 0.5f)
                    val roundT = (top / total).coerceIn(0f, 0.5f)
                    val item = remember(settings.topBarTheme, accent, roundB, roundT) {
                        OverlayItem.Gl(
                            0f, 0f, 0f, 0f, TopBarThemes.frag(settings.topBarTheme), "",
                            mapOf("uAccent" to listOf(accent.red, accent.green, accent.blue, 1f), "uR" to roundB, "uRt" to roundT),
                            null, 0.5f, 15, false, Color.Transparent, 1f, 0f,
                            pluginId = "builtin.topbar", auto = true, minScale = 0.5f
                        )
                    }
                    GlItemLayer(item)
                }
            }
        }
        if (settings.topBarDim > 0.01f && settings.topBarMode != TopBarMode.PLAIN) {
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = settings.topBarDim)))
        }
    }
}

/** Settings: Clipboard page, section "Top bar". */
@Composable
internal fun TopBarSettings(settings: KeyboardSettings) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { TopBarImage.import(context, uri) }
            if (ok) KeyboardPrefs.edit(context) {
                putString("top_bar_mode", TopBarMode.IMAGE)
                putLong("top_bar_stamp", System.currentTimeMillis())
            } else Toast.makeText(context, tr("Не удалось открыть картинку"), Toast.LENGTH_LONG).show()
        }
    }
    SettingsSection("Верхняя полоса") {
        ChoiceItem(
            Icons.Rounded.Wallpaper, "Верхняя полоса",
            "Строка постоянной высоты над панелью инструментов. Предложение вставки показывается внутри неё, поэтому клавиатура не меняет высоту. «Обычная» — как раньше",
            listOf(TopBarMode.PLAIN to "Обычная", TopBarMode.IMAGE to "Картинка", TopBarMode.THEME to "Тема"), settings.topBarMode
        ) { v -> KeyboardPrefs.edit(context) { putString("top_bar_mode", v) } }
        if (settings.topBarMode == TopBarMode.THEME) {
            ChoiceItem(
                Icons.Rounded.Image, "Тема", "Медленная анимация с низкой частотой кадров. В режиме экономии заряда стоит на месте",
                TopBarThemes.all, settings.topBarTheme
            ) { v -> KeyboardPrefs.edit(context) { putString("top_bar_theme", v) } }
        }
        if (settings.topBarMode == TopBarMode.IMAGE) {
            ActionItem(
                Icons.Rounded.AddPhotoAlternate, "Картинка",
                if (TopBarImage.exists(context)) "Нажмите, чтобы выбрать другую картинку" else "Выберите картинку из галереи. Она копируется и уменьшается, поэтому оригинал можно удалить",
                onClick = { picker.launch("image/*") }
            )
            if (TopBarImage.exists(context)) {
                ChoiceItem(
                    Icons.Rounded.Image, "Вписывание",
                    "«Заполнить» обрезает картинку по полосе, «Вписать» показывает её целиком (свободное место занимает её размытая копия), «Растянуть» подгоняет без обрезки, но искажает",
                    listOf("FILL" to "Заполнить", "FIT" to "Вписать", "STRETCH" to "Растянуть"), settings.topBarFit
                ) { v -> KeyboardPrefs.edit(context) { putString("top_bar_fit", v) } }
                SliderItem(
                    icon = Icons.Rounded.SwapVert, title = "Часть картинки: вверх — вниз",
                    value = settings.topBarPicY, range = -1f..1f,
                    format = { "${((it + 1f) * 50f).roundToInt()}%" },
                    onCommit = { v -> KeyboardPrefs.edit(context) { putFloat("top_bar_pic_y", v) } }
                )
                SliderItem(
                    icon = Icons.Rounded.SwapHoriz, title = "Часть картинки: влево — вправо",
                    value = settings.topBarPicX, range = -1f..1f,
                    format = { "${((it + 1f) * 50f).roundToInt()}%" },
                    onCommit = { v -> KeyboardPrefs.edit(context) { putFloat("top_bar_pic_x", v) } }
                )
                SliderItem(
                    icon = Icons.Rounded.OpenInFull, title = "Масштаб картинки",
                    value = settings.topBarPicZoom, range = 1f..3f,
                    format = { "×" + String.format(java.util.Locale.US, "%.1f", it) },
                    onCommit = { v -> KeyboardPrefs.edit(context) { putFloat("top_bar_pic_zoom", v) } }
                )
                ActionItem(Icons.Rounded.RestartAlt, "Сбросить положение картинки", null, onClick = {
                    KeyboardPrefs.edit(context) {
                        putFloat("top_bar_pic_x", 0f)
                        putFloat("top_bar_pic_y", 0f)
                        putFloat("top_bar_pic_zoom", 1f)
                    }
                })
                ActionItem(
                    Icons.Rounded.Close, "Убрать картинку", null,
                    onClick = {
                        TopBarImage.remove(context)
                        KeyboardPrefs.edit(context) { putLong("top_bar_stamp", System.currentTimeMillis()) }
                    }
                )
            }
        }
        if (settings.topBarMode != TopBarMode.PLAIN) {
            SliderItem(
                icon = Icons.Rounded.Opacity, title = "Прозрачность вставки",
                value = 1f - settings.topBarOfferAlpha, range = 0f..1f,
                format = { "${(it * 100).roundToInt()}%" },
                onCommit = { v -> KeyboardPrefs.edit(context) { putFloat("top_bar_offer_alpha", 1f - v) } }
            )
            SliderItem(
                icon = Icons.Rounded.Image, title = "Затемнение под предложением",
                value = settings.topBarDim, range = 0f..0.7f,
                format = { "${(it * 100).roundToInt()}%" },
                onCommit = { v -> KeyboardPrefs.edit(context) { putFloat("top_bar_dim", v) } }
            )
        }
    }
}

/** Settings: Size and position page, section "Top bar": the sizes of the bar's backdrop. */
@Composable
internal fun TopBarSizeSettings(settings: KeyboardSettings) {
    val context = LocalContext.current
    SettingsSection("Верхняя полоса (вставка)") {
        SliderItem(
            icon = Icons.Rounded.Height, title = "Высота строки вставки",
            value = settings.topBarHeightDp, range = 28f..80f,
            format = { "${it.roundToInt()} dp" },
            onCommit = { v -> KeyboardPrefs.edit(context) { putFloat("top_bar_height_dp", v) } }
        )
        SliderItem(
            icon = Icons.Rounded.AspectRatio, title = "Масштаб полосы (DPI)",
            value = settings.topBarScale, range = 0.7f..1.5f,
            format = { "${(it * 100).roundToInt()}%" },
            onCommit = { v -> KeyboardPrefs.edit(context) { putFloat("top_bar_scale", v) } }
        )
        SliderItem(
            icon = Icons.Rounded.Straighten, title = "Отступы полосы по бокам",
            value = settings.topBarSideDp, range = 0f..96f,
            format = { "${it.roundToInt()} dp" },
            onCommit = { v -> KeyboardPrefs.edit(context) { putFloat("top_bar_side_dp", v) } }
        )
        SliderItem(
            icon = Icons.Rounded.VerticalAlignBottom, title = "Отступ полосы сверху",
            value = settings.topBarTopDp, range = 0f..16f,
            format = { "${it.roundToInt()} dp" },
            onCommit = { v -> KeyboardPrefs.edit(context) { putFloat("top_bar_top_dp", v) } }
        )
        SliderItem(
            icon = Icons.Rounded.RoundedCorner, title = "Скругление снизу",
            value = settings.topBarRoundBottomDp, range = 0f..48f,
            format = { "${it.roundToInt()} dp" },
            onCommit = { v -> KeyboardPrefs.edit(context) { putFloat("top_bar_round_bottom_dp", v) } }
        )
        SliderItem(
            icon = Icons.Rounded.RoundedCorner, title = "Скругление сверху",
            value = settings.topBarRoundTopDp, range = 0f..48f,
            format = { "${it.roundToInt()} dp" },
            onCommit = { v -> KeyboardPrefs.edit(context) { putFloat("top_bar_round_top_dp", v) } }
        )
        ActionItem(Icons.Rounded.RestartAlt, "Сбросить размеры полосы", "Высота, масштаб, отступы и скругление — как по умолчанию", onClick = {
            KeyboardPrefs.edit(context) {
                putFloat("top_bar_height_dp", 40f)
                putFloat("top_bar_scale", 1f)
                putFloat("top_bar_side_dp", 0f)
                putFloat("top_bar_top_dp", 0f)
                putFloat("top_bar_round_bottom_dp", 28f)
                putFloat("top_bar_round_top_dp", 0f)
            }
        })
    }
}
