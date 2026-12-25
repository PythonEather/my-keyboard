package com.expressive.keyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Color as AColor
import android.media.AudioAttributes
import android.media.SoundPool
import android.net.Uri
import android.os.Build
import android.util.Base64
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

internal fun ts(ru: String, en: String): String = if (I18n.lang == "ru") ru else en

private fun hex(argb: Int): String = String.format("#%08X", argb)

// ------------------------------------------------------------------ colour variables

/** "$name" in a theme is replaced with the colour from "vars" before the theme is read. */
object ThemeVars {
    fun resolve(skin: JSONObject): JSONObject {
        val light = skin.optJSONObject("vars")
        val dark = skin.optJSONObject("dark")?.optJSONObject("vars")
        if (light == null && dark == null) return skin
        val base = map(light)
        val out = walk(skin, base) as JSONObject
        skin.optJSONObject("dark")?.let { out.put("dark", walk(it, base + map(dark))) }
        return out
    }

    private fun map(o: JSONObject?): Map<String, String> {
        val out = HashMap<String, String>()
        o?.keys()?.forEach { out[it] = o.optString(it) }
        return out
    }

    private fun walk(v: Any?, vars: Map<String, String>): Any? = when (v) {
        is JSONObject -> JSONObject().also { out ->
            // a key's own label may be "$": it is text, not a variable
            v.keys().forEach { k -> if (k != "vars") out.put(k, if (k == "label" || k == "image") v.opt(k) else walk(v.opt(k), vars)) }
        }
        is JSONArray -> JSONArray().also { out -> for (i in 0 until v.length()) out.put(walk(v.opt(i), vars)) }
        is String -> if (v.length > 1 && v[0] == '$') vars[v.substring(1)] ?: v else v
        else -> v
    }
}

// ------------------------------------------------------------------ background picture of a theme

object ThemePicture {
    private val cache = LinkedHashMap<String, ImageBitmap>()

    @Synchronized
    fun decode(b64: String): ImageBitmap? {
        if (b64.isEmpty()) return null
        cache[b64]?.let { return it }
        val image = runCatching {
            val bytes = Base64.decode(b64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }.getOrNull() ?: return null
        if (cache.size >= 3) cache.remove(cache.keys.first())
        cache[b64] = image
        return image
    }
}

/** Centre crop over the whole keyboard. */
internal fun DrawScope.drawThemePicture(image: ImageBitmap, area: Size) {
    if (area.width < 1f || area.height < 1f) return
    val scale = max(area.width / image.width, area.height / image.height)
    val w = (area.width / scale).roundToInt().coerceIn(1, image.width)
    val h = (area.height / scale).roundToInt().coerceIn(1, image.height)
    drawImage(
        image, srcOffset = IntOffset((image.width - w) / 2, (image.height - h) / 2), srcSize = IntSize(w, h),
        dstSize = IntSize(area.width.roundToInt(), area.height.roundToInt())
    )
}

// ------------------------------------------------------------------ per-key sounds of a theme

object ThemeSound {
    /** The look that is on the keyboard now. */
    @Volatile var skin: KeyboardSkin? = null
    private var pool: SoundPool? = null
    private val ids = HashMap<String, Int>()
    private val loaded = ConcurrentHashMap.newKeySet<Int>()
    @Volatile private var pending = 0

    fun play(context: Context, styleId: String, special: Boolean, volume: Float) {
        val style = KeySoundStyle.fromId(styleId)
        if (style !in KeySoundStyle.synthesized) return
        val sp = pool ?: SoundPool.Builder().setMaxStreams(4).setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        ).build().also { new ->
            new.setOnLoadCompleteListener { p, id, status ->
                if (status == 0) {
                    loaded.add(id)
                    if (pending == id) { pending = 0; p.play(id, volume, volume, 1, 0, 1f) }
                }
            }
            pool = new
        }
        val name = "$styleId:$special"
        val id = ids[name] ?: run {
            val file = KeySounds.files(context, style)?.get(if (special) 1 else 0) ?: return
            sp.load(file.absolutePath, 1).also { ids[name] = it }
        }
        if (id in loaded) sp.play(id, volume, volume, 1, 0, 1f) else pending = id
    }
}

// ------------------------------------------------------------------ photo helpers

private fun loadScaled(context: Context, uri: Uri, max: Int): Bitmap? = runCatching {
    fun size(w: Int, h: Int): Pair<Int, Int> {
        val k = minOf(1f, max.toFloat() / maxOf(w, h))
        return (w * k).toInt().coerceAtLeast(1) to (h * k).toInt().coerceAtLeast(1)
    }
    if (Build.VERSION.SDK_INT >= 28) {
        // ImageDecoder also turns camera photos the right way up
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val (w, h) = size(info.size.width, info.size.height)
            decoder.setTargetSize(w, h)
        }
    } else {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= max) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        bitmap?.let { val (w, h) = size(it.width, it.height); Bitmap.createScaledBitmap(it, w, h, true) }
    }
}.getOrNull()

/** Background and accent of a picture. */
private fun paletteOf(bitmap: Bitmap): Pair<Int, Int> {
    val px = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(px, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    val groups = px.toList()
        .groupBy { (AColor.red(it) shr 5 shl 6) or (AColor.green(it) shr 5 shl 3) or (AColor.blue(it) shr 5) }
        .values.sortedByDescending { it.size }
    fun average(l: List<Int>) = AColor.rgb(
        l.sumOf { AColor.red(it) } / l.size, l.sumOf { AColor.green(it) } / l.size, l.sumOf { AColor.blue(it) } / l.size
    )
    val background = average(groups.first())
    val hsv = FloatArray(3)
    val accent = groups.take(16).map(::average).maxByOrNull { AColor.colorToHSV(it, hsv); hsv[1] * hsv[2] } ?: background
    return background to accent
}

private fun applyPalette(background: Int, accent: Int) = ThemeEditor.update { o ->
    val dark = ThemeEditor.editDark
    val skin = ThemeEditor.target(o, emptyList(), true)!!
    val vars = skin.optJSONObject("vars") ?: JSONObject().also { skin.put("vars", it) }
    val prefix = if (dark) "photoDark_" else "photo_"
    fun v(name: String, c: Int): String { vars.put(prefix + name, hex(c)); return "$" + prefix + name }
    val dim = ColorUtils.calculateLuminance(background) < 0.4
    fun on(c: Int) = if (ColorUtils.calculateLuminance(c) < 0.4) 0xFFFFFFFF.toInt() else 0xFF1B1B1F.toInt()
    val key = ColorUtils.blendARGB(background, AColor.WHITE, if (dim) 0.14f else 0.65f)
    val func = ColorUtils.blendARGB(background, if (dim) AColor.WHITE else AColor.BLACK, if (dim) 0.07f else 0.10f)
    val bg = v("bg", background)
    val k = v("key", key)
    val kt = v("keyText", on(key))
    val f = v("func", func)
    val ft = v("funcText", on(func))
    val a = v("accent", accent)
    val at = v("accentText", on(accent))
    val colors = skin.optJSONObject("colors") ?: JSONObject().also { skin.put("colors", it) }
    listOf("background" to bg, "key" to k, "keyText" to kt, "func" to f, "funcText" to ft, "accent" to a, "accentText" to at)
        .forEach { (n, value) -> colors.put(n, value) }
    ThemeEditor.target(o, listOf("keyboard"), true)!!.put("background", bg)
    listOf("*" to (k to kt), "func" to (f to ft), "enter" to (a to at)).forEach { (group, c) ->
        ThemeEditor.target(o, listOf("keys", group), true)!!.put("background", c.first).put("text", c.second)
    }
}

// ------------------------------------------------------------------ variables

/** Equal colours of the current variant become one variable each. */
private fun makeVariables() = ThemeEditor.update { o ->
    val skin = ThemeEditor.target(o, emptyList(), true)!!
    val vars = skin.optJSONObject("vars") ?: JSONObject().also { skin.put("vars", it) }
    val prefix = if (ThemeEditor.editDark) "d" else "c"
    val byHex = HashMap<String, String>()
    vars.keys().forEach { byHex[vars.optString(it).uppercase()] = it }
    var n = 1
    fun walk(v: Any?): Any? {
        when (v) {
            is JSONObject -> v.keys().asSequence().toList().forEach { k ->
                if (k !in setOf("vars", "dark", "label", "image", "options")) v.put(k, walk(v.opt(k)))
            }
            is JSONArray -> for (i in 0 until v.length()) v.put(i, walk(v.opt(i)))
            is String -> if (v.startsWith("#") && PluginParser.parseColor(v) != null) {
                return "$" + byHex.getOrPut(v.uppercase()) {
                    while (vars.has(prefix + n)) n++
                    (prefix + n).also { vars.put(it, v) }
                }
            }
        }
        return v
    }
    walk(skin)
}

/** Deleting a variable leaves its colour where it was used. */
private fun removeVariable(name: String, value: String) = ThemeEditor.update { o ->
    fun walk(v: Any?): Any? {
        when (v) {
            is JSONObject -> if (v.optJSONObject("vars")?.has(name) != true) {
                v.keys().asSequence().toList().forEach { k -> if (k != "vars" && k != "label") v.put(k, walk(v.opt(k))) }
            }
            is JSONArray -> for (i in 0 until v.length()) v.put(i, walk(v.opt(i)))
            is String -> if (v == "$$name") return value
        }
        return v
    }
    val skin = ThemeEditor.target(o, emptyList(), true)!!
    skin.optJSONObject("vars")?.remove(name)
    walk(skin)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StudioVarChips(path: List<String>, field: String) {
    val vars = ThemeEditor.vars()
    if (vars.isEmpty()) return
    val current = ThemeEditor.get(path, field) as? String
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        vars.forEach { (name, value) ->
            FilterChip(
                selected = current == "$$name", onClick = { ThemeEditor.set(path, field, "$$name") }, label = { Text("$$name") },
                leadingIcon = { Box(Modifier.size(12.dp).clip(CircleShape).background(Color(PluginParser.parseColor(value) ?: 0))) }
            )
        }
    }
}

@Composable
internal fun StudioVariables() {
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<String?>(null) }
    val vars = ThemeEditor.vars()
    SettingsSection(ts("Переменные цвета", "Colour variables")) {
        vars.forEach { (name, value) ->
            GroupItem(onClick = { editing = name }) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(32.dp).clip(CircleShape).background(Color(PluginParser.parseColor(value) ?: 0)))
                    Text("$$name", Modifier.weight(1f))
                    // a variable inherited from the light variant is deleted there
                    if (ThemeEditor.get(listOf("vars"), name) != null) IconButton(onClick = { removeVariable(name, value) }) { Icon(Icons.Rounded.Close, ts("Удалить", "Delete")) }
                }
            }
        }
        GroupItem {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { makeVariables() }, modifier = Modifier.fillMaxWidth()) { Text(ts("Цвета темы → в переменные", "Turn theme colours into variables")) }
                OutlinedButton(onClick = { adding = true }, modifier = Modifier.fillMaxWidth()) { Text(ts("Новая переменная", "New variable")) }
            }
        }
    }
    if (adding) TextInputDialog(ts("Новая переменная", "New variable"), "", ts("Имя латиницей", "Name, Latin letters"), onDismiss = { adding = false }) { t ->
        adding = false
        val name = t.filter { it.isLetterOrDigit() || it == '_' }.take(20)
        if (name.isNotEmpty()) { ThemeEditor.set(listOf("vars"), name, "#FF4F6BFF"); editing = name }
    }
    editing?.let { name ->
        ColorPickerDialog("$$name", PluginParser.parseColor(vars[name] ?: "") ?: 0xFF4F6BFF.toInt(), allowAuto = false, onDismiss = { editing = null }, withAlpha = true) { c ->
            ThemeEditor.set(listOf("vars"), name, hex(c))
            editing = null
        }
    }
}

// ------------------------------------------------------------------ orbs

@Composable
internal fun StudioOrbs() {
    var picking by remember { mutableStateOf<Int?>(null) }
    val array = ThemeEditor.effective(listOf("keyboard"), "orbs") as? JSONArray
    val orbs = (0 until (array?.length() ?: 0)).mapNotNull { array?.optJSONObject(it) }
    fun write(list: List<JSONObject>) = ThemeEditor.set(listOf("keyboard"), "orbs", if (list.isEmpty()) null else JSONArray(list))
    fun change(i: Int, key: String, value: Any) = write(orbs.mapIndexed { n, o -> if (n == i) JSONObject(o.toString()).put(key, value) else o })
    SettingsSection(ts("Световые пятна", "Light orbs")) {
        orbs.forEachIndexed { i, orb ->
            GroupItem {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(32.dp).clip(CircleShape).background(Color(ThemeEditor.color(orb.optString("color")) ?: 0)).clickable { picking = i })
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { write(orbs.filterIndexed { n, _ -> n != i }) }) { Icon(Icons.Rounded.Close, ts("Удалить", "Delete")) }
                    }
                    listOf("x" to 0f..1f, "y" to 0f..1f, "r" to 0.05f..1f).forEach { (k, range) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(if (k == "r") ts("Размер", "Size") else k.uppercase(), Modifier.width(56.dp))
                            var local by remember(i, k, orb.optDouble(k, 0.5)) { mutableFloatStateOf(orb.optDouble(k, 0.5).toFloat().coerceIn(range)) }
                            Slider(value = local, onValueChange = { local = it }, onValueChangeFinished = { change(i, k, (local * 100).roundToInt() / 100.0) }, valueRange = range)
                        }
                    }
                }
            }
        }
        if (orbs.size < 8) GroupItem {
            OutlinedButton(
                onClick = { write(orbs + JSONObject().put("color", "#804F6BFF").put("x", 0.25 + 0.2 * (orbs.size % 4)).put("y", 0.4).put("r", 0.35)) },
                modifier = Modifier.fillMaxWidth().padding(16.dp)
            ) { Text(ts("Добавить пятно", "Add orb")) }
        }
    }
    picking?.let { i ->
        ColorPickerDialog(ts("Цвет пятна", "Orb colour"), ThemeEditor.color(orbs.getOrNull(i)?.optString("color")) ?: 0x804F6BFF.toInt(), allowAuto = false, onDismiss = { picking = null }, withAlpha = true) { c ->
            change(i, "color", hex(c))
            picking = null
        }
    }
}

// ------------------------------------------------------------------ media and export

/** Picks a photo, shrinks it and hands it over as the text a theme stores. */
@Composable
internal fun rememberThemePicturePicker(onData: (String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val done by rememberUpdatedState(onData)
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            val data = withContext(Dispatchers.Default) {
                loadScaled(context, uri, 720)?.let { bitmap ->
                    val out = ByteArrayOutputStream()
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 75, out)
                    Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                }
            }
            if (data == null) Toast.makeText(context, ts("Не удалось открыть картинку", "Could not open the picture"), Toast.LENGTH_SHORT).show()
            else done(data)
        }
    }
    return { pick.launch("image/*") }
}

@Composable
internal fun StudioMedia() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun failed() = Toast.makeText(context, ts("Не удалось открыть картинку", "Could not open the picture"), Toast.LENGTH_SHORT).show()
    val palettePick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            val colors = withContext(Dispatchers.Default) { loadScaled(context, uri, 64)?.let(::paletteOf) }
            if (colors == null) failed() else applyPalette(colors.first, colors.second)
        }
    }
    val pickPicture = rememberThemePicturePicker { ThemeEditor.set(listOf("keyboard"), "image", it) }
    SettingsSection(ts("Медиа", "Media")) {
        GroupItem {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { palettePick.launch("image/*") }, modifier = Modifier.fillMaxWidth()) { Text(ts("Палитра из фото", "Palette from a photo")) }
                OutlinedButton(onClick = pickPicture, modifier = Modifier.fillMaxWidth()) { Text(ts("Картинка фона темы", "Theme background picture")) }
                if (ThemeEditor.get(listOf("keyboard"), "image") != null) {
                    TextButton(onClick = { ThemeEditor.set(listOf("keyboard"), "image", null) }, modifier = Modifier.fillMaxWidth()) { Text(ts("Убрать картинку", "Remove picture")) }
                }
            }
        }
    }
}

@Composable
internal fun StudioExport() {
    val context = LocalContext.current
    fun write(uri: Uri?, body: (OutputStream) -> Unit) {
        if (uri == null) return
        val ok = runCatching { context.contentResolver.openOutputStream(uri)!!.use(body) }.isSuccess
        Toast.makeText(context, if (ok) ts("Сохранено", "Saved") else ts("Не удалось сохранить", "Could not save"), Toast.LENGTH_SHORT).show()
    }
    fun bytes() = ThemeEditor.root().toString(2).toByteArray()
    val json = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> write(uri) { it.write(bytes()) } }
    val zip = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        write(uri) { out ->
            val z = ZipOutputStream(out)
            z.putNextEntry(ZipEntry("plugin.json"))
            z.write(bytes())
            z.closeEntry()
            z.finish()
        }
    }
    val name = ThemeEditor.root().optString("name").replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().ifEmpty { "theme" }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { json.launch("$name.json") }, modifier = Modifier.weight(1f)) { Text(ts("Сохранить .json", "Save .json")) }
        OutlinedButton(onClick = { zip.launch("$name.zip") }, modifier = Modifier.weight(1f)) { Text(ts("Сохранить .zip", "Save .zip")) }
    }
}

// ------------------------------------------------------------------ undo, layers, key tools

/** The layer tree: tap a layer to edit it. */
@Composable
internal fun StudioLayers(onOpen: (section: String, group: String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val root = ThemeEditor.root()
    val custom = ThemeEditor.target(root, listOf("keys"), false)?.keys()?.asSequence()?.filter { it.startsWith("key:") }?.toList().orEmpty()
    fun own(group: String) = (ThemeEditor.target(root, listOf("keys", group), false)?.length() ?: 0) > 0
    TextButton(onClick = { open = !open }) {
        Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
        Text(ts("Слои", "Layers"))
    }
    if (!open) return
    @Composable
    fun layer(title: String, depth: Int, section: String, group: String? = null) {
        val selected = group != null && group == ThemeEditor.group
        Text(
            (if (group != null && own(group)) "● " else "○ ") + title,
            Modifier.fillMaxWidth().clickable { onOpen(section, group) }.padding(start = (12 + depth * 18).dp, top = 7.dp, bottom = 7.dp),
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
        )
    }
    Column {
        layer(ts("Фон", "Background"), 0, "colors")
        layer(ts("Пятна и картинка", "Orbs and picture"), 1, "studio")
        layer(ts("Все клавиши", "All keys"), 0, "keys", "*")
        layer(ts("Буквы", "Letters"), 1, "keys", "letter")
        layer(ts("Цифры", "Digits"), 2, "keys", "digit")
        layer(ts("Служебные", "Function keys"), 1, "keys", "func")
        listOf("shift" to "Shift", "backspace" to "Backspace", "mode" to "?123", "globe" to "Globe", "emoji" to "Emoji")
            .forEach { (id, title) -> layer(title, 2, "keys", id) }
        layer("Space", 1, "keys", "space")
        layer("Enter", 1, "keys", "enter")
        custom.forEach { layer(it.removePrefix("key:"), 1, "keys", it) }
        layer(ts("Панели и подсказки", "Panels and popups"), 0, "panels")
    }
}

/** Copy and paste of a group's style, and the sound of the group. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StudioKeyTools(group: String, settings: KeyboardSettings) {
    val context = LocalContext.current
    val path = listOf("keys", group)
    val sound = ThemeEditor.effective(path, "sound") as? String
    GroupItem {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { ThemeEditor.copied = ThemeEditor.target(ThemeEditor.root(), path, false)?.toString() ?: "{}" },
                    modifier = Modifier.weight(1f)
                ) { Text(ts("Копировать стиль", "Copy style")) }
                Button(
                    onClick = {
                        val style = ThemeEditor.copied
                        if (style != null) ThemeEditor.update { ThemeEditor.target(it, listOf("keys"), true)!!.put(group, JSONObject(style)) }
                    },
                    enabled = ThemeEditor.copied != null, modifier = Modifier.weight(1f)
                ) { Text(ts("Вставить", "Paste")) }
            }
            Text(ts("Звук клавиши", "Key sound"), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = sound == null, onClick = { ThemeEditor.set(path, "sound", null) }, label = { Text(ts("Как в настройках", "From settings")) })
                KeySoundStyle.synthesized.forEach { s ->
                    FilterChip(selected = sound == s.id, onClick = {
                        ThemeEditor.set(path, "sound", s.id)
                        ThemeSound.play(context, s.id, false, settings.soundVolume.coerceAtLeast(0.3f))
                    }, label = { Text(tr(s.title)) })
                }
            }
        }
    }
}
