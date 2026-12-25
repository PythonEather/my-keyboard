@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.expressive.keyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Pictures on keys and the built-in moving wallpapers. */
internal object KeyArt {
    private const val SPAN = "span"
    private const val PREFIX = "keyart_"
    var tint by mutableStateOf(true)
        private set
    var moving by mutableStateOf("NONE")
        private set
    var pictures by mutableStateOf<Map<String, ImageBitmap>>(emptyMap())
        private set
    private var loaded = false
    private val main = Handler(Looper.getMainLooper())

    val span: ImageBitmap? get() = pictures[SPAN]

    fun id(key: KeyModel): String = if (key.type == KeyType.CHARACTER) key.label.lowercase() else key.type.name
    fun has(key: KeyModel): Boolean = pictures.containsKey(id(key)) || span != null

    private fun file(context: Context, id: String) =
        File(context.filesDir, PREFIX + id.toByteArray().joinToString("") { "%02x".format(it) } + ".png")

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val sp = KeyboardPrefs.prefs(context)
        tint = sp.getBoolean("key_art_tint", true)
        moving = sp.getString("moving_wall", "NONE") ?: "NONE"
        reload(context.applicationContext)
    }

    private fun reload(app: Context) {
        Thread {
            val map = HashMap<String, ImageBitmap>()
            app.filesDir.listFiles()?.filter { it.name.startsWith(PREFIX) && it.name.endsWith(".png") }?.forEach { f ->
                runCatching {
                    val hex = f.name.removePrefix(PREFIX).removeSuffix(".png")
                    val id = String(ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() })
                    BitmapFactory.decodeFile(f.path)?.let { map[id] = it.asImageBitmap() }
                }
            }
            main.post { pictures = map }
        }.start()
    }

    /** Resizes the picture once and saves it. A null [id] means one picture across all keys. */
    fun import(context: Context, uri: Uri, id: String?, done: (Boolean) -> Unit) {
        val app = context.applicationContext
        val limit = if (id == null) 1440 else 256
        Thread {
            val ok = runCatching {
                val bmp: Bitmap = if (Build.VERSION.SDK_INT >= 28) {
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(app.contentResolver, uri)) { d, info, _ ->
                        val s = min(1f, limit.toFloat() / max(info.size.width, info.size.height))
                        d.setTargetSize(max(1, (info.size.width * s).toInt()), max(1, (info.size.height * s).toInt()))
                        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    }
                } else {
                    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    app.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, o) }
                    var sample = 1
                    while (max(o.outWidth, o.outHeight) / sample > limit) sample *= 2
                    app.contentResolver.openInputStream(uri)!!.use {
                        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })!!
                    }
                }
                file(app, id ?: SPAN).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }.isSuccess
            main.post { if (ok) reload(app); done(ok) }
        }.start()
    }

    fun remove(context: Context, id: String?) {
        file(context, id ?: SPAN).delete()
        reload(context.applicationContext)
    }

    fun changeTint(context: Context, v: Boolean) {
        tint = v
        KeyboardPrefs.edit(context) { putBoolean("key_art_tint", v) }
    }

    fun changeMoving(context: Context, v: String) {
        moving = v
        KeyboardPrefs.edit(context) { putString("moving_wall", v) }
    }
}

internal class ArtFrame { var coords: LayoutCoordinates? = null }

private fun DrawScope.cover(img: ImageBitmap, area: Size, origin: Offset) {
    val s = max(area.width / img.width, area.height / img.height)
    val w = img.width * s
    val h = img.height * s
    drawImage(
        img,
        dstOffset = IntOffset((origin.x + (area.width - w) / 2f).roundToInt(), (origin.y + (area.height - h) / 2f).roundToInt()),
        dstSize = IntSize(w.roundToInt(), h.roundToInt())
    )
}

/** Draws the key's own picture, or its part of the shared picture, clipped to the key shape. */
@Composable
internal fun Modifier.keyArt(key: KeyModel, settings: KeyboardSettings, palette: KeyPalette, frame: ArtFrame): Modifier {
    val own = KeyArt.pictures[KeyArt.id(key)]
    val img = own ?: KeyArt.span ?: return this
    val tint = KeyArt.tint
    val cap = with(LocalDensity.current) { settings.cornerRadiusDp.dp.toPx() }
    var pos by remember { mutableStateOf(Offset.Zero) }
    var area by remember { mutableStateOf(Size.Zero) }
    return this
        .onGloballyPositioned { c ->
            val f = frame.coords
            if (f != null && f.isAttached) {
                pos = f.localPositionOf(c, Offset.Zero)
                area = Size(f.size.width.toFloat(), f.size.height.toFloat())
            }
        }
        .drawBehind {
            var r = keyShapeFractions(key.type, key.shape).first * min(size.width, size.height)
            if (key.type == KeyType.CHARACTER && key.shape == null) r = min(r, cap)
            val path = Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(r))) }
            clipPath(path) {
                if (own != null) cover(img, size, Offset.Zero)
                else if (area != Size.Zero) cover(img, area, Offset(-pos.x, -pos.y))
                if (tint) drawRect(palette.letter.copy(alpha = 0.4f))
            }
        }
}

/** Waves, shapes or stars. Stands still while the keyboard is hidden. */
@Composable
internal fun MovingWallpaper(kind: String, color: Color, animate: Boolean, modifier: Modifier) {
    val view = LocalView.current
    var t by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(animate) {
        while (animate) {
            val shown = view.windowVisibility == View.VISIBLE && view.isShown
            delay(if (shown) 33L else 500L)
            if (shown) t += 0.033f
        }
    }
    Canvas(modifier.clipToBounds()) {
        val w = size.width
        val h = size.height
        when (kind) {
            "WAVES" -> for (n in 0..2) {
                val p = Path()
                p.moveTo(0f, h)
                for (i in 0..24) {
                    val x = w * i / 24f
                    p.lineTo(x, h * (0.35f + n * 0.2f) + sin(i / 24f * 2f * PI.toFloat() + t * (1f + n * 0.4f) + n) * h * 0.07f)
                }
                p.lineTo(w, h)
                p.close()
                drawPath(p, color.copy(alpha = 0.18f))
            }
            "SHAPES" -> for (n in 0..5) {
                val r = h * (0.09f + (n % 3) * 0.04f)
                val cx = w * ((n * 0.19f + 0.05f + t * 0.012f * (1 + n % 2)) % 1.1f)
                val cy = h * (0.2f + (n * 0.31f) % 0.7f) + sin(t * 0.6f + n) * h * 0.06f
                val lobes = 4 + n % 4 * 2
                val p = Path()
                for (i in 0..72) {
                    val a = i / 72f * 2f * PI.toFloat()
                    val rr = r * (1f + 0.12f * cos(lobes * a))
                    val x = cx + rr * cos(a + t * 0.3f)
                    val y = cy + rr * sin(a + t * 0.3f)
                    if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                }
                p.close()
                if (n % 2 == 0) drawPath(p, color.copy(alpha = 0.28f)) else drawPath(p, color.copy(alpha = 0.45f), style = Stroke(3.dp.toPx()))
            }
            "STARS" -> for (n in 0 until 45) {
                val x = w * ((n * 0.6180339f) % 1f)
                val y = h * ((n * 0.3819661f + t * 0.01f * (1 + n % 3)) % 1f)
                val a = 0.35f + 0.35f * sin(t * 2f + n)
                drawCircle(color.copy(alpha = a.coerceIn(0.05f, 0.8f)), (1 + n % 3).dp.toPx(), Offset(x, y))
            }
        }
    }
}

/** Settings: moving wallpaper, one picture across the keys, pictures on single keys, and the start screen. */
@Composable
internal fun KeyArtSection(settings: KeyboardSettings) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { KeyArt.load(context) }
    var target by rememberSaveable { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) KeyArt.import(context, uri, target.ifEmpty { null }) { ok ->
            if (!ok) Toast.makeText(context, tr("Не удалось открыть картинку"), Toast.LENGTH_LONG).show()
        }
    }
    fun pick(id: String) {
        target = id
        picker.launch("image/*")
    }
    SettingsSection("Обои и клавиши") {
        ChoiceItem(
            Icons.Rounded.Animation, "Движущиеся обои", "Видео не нужно",
            listOf("NONE" to "Выкл", "WAVES" to "Волны", "SHAPES" to "Фигуры", "STARS" to "Звёзды"),
            KeyArt.moving
        ) { v -> KeyArt.changeMoving(context, v) }
        ActionItem(
            Icons.Rounded.Image, "Одна картинка на все клавиши", "Видна только внутри клавиш",
            onClick = { pick("") },
            trailing = if (KeyArt.span != null) {
                { IconButton(onClick = { KeyArt.remove(context, null) }) { Icon(Icons.Rounded.Delete, null) } }
            } else null
        )
        ToggleItem(Icons.Rounded.Opacity, "Подложка поверх картинки", "Полупрозрачный цвет клавиши, буквы читаются лучше", KeyArt.tint) { v ->
            KeyArt.changeTint(context, v)
        }
        GroupItem(onClick = null) {
            Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tr("Нажмите клавишу, чтобы выбрать картинку. Удерживайте, чтобы убрать."), Modifier.padding(8.dp))
                val rows = listOf(
                    "qwertyuiop".map { it.toString() to it.toString() },
                    "asdfghjkl".map { it.toString() to it.toString() },
                    listOf(KeyType.SHIFT.name to "⇧") + "zxcvbnm".map { it.toString() to it.toString() } + (KeyType.BACKSPACE.name to "⌫"),
                    listOf(KeyType.SPACE.name to "␣", KeyType.ENTER.name to "↵")
                )
                rows.forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        row.forEach { (id, label) ->
                            val img = KeyArt.pictures[id]
                            Box(
                                Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.secondaryContainer)
                                    .drawBehind { if (img != null) cover(img, size, Offset.Zero) }
                                    .combinedClickable(onClick = { pick(id) }, onLongClick = { KeyArt.remove(context, id) }),
                                contentAlignment = Alignment.Center
                            ) { Text(label, color = MaterialTheme.colorScheme.onSecondaryContainer) }
                        }
                    }
                }
            }
        }
    }
    SettingsSection("Стартовый экран") {
        ActionItem(Icons.Rounded.Replay, "Показать стартовый экран снова", null, onClick = { Onboarding.replay = true })
    }
}
