package com.expressive.keyboard

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaPlayer
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private val S_BACK = Color(0xFF232323)
private val S_PANEL = Color(0xFF383838)
private val S_VIEW = Color(0xFF282828)
private val S_PICK = Color(0xFF3E5F96)
private val S_TEXT = Color(0xFFD8D8D8)
private val S_WAVE = Color(0xFFF2A33A)

@Composable
private fun SText(text: String, modifier: Modifier = Modifier, color: Color = S_TEXT) =
    Text(text, modifier, color = color, fontSize = 12.sp, maxLines = 1)

@Composable
private fun SBtn(text: String, selected: Boolean = false, onClick: () -> Unit) {
    KitButton(text, selected = selected, onClick = onClick)
}

@Composable
private fun SSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit, onDone: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().height(30.dp), verticalAlignment = Alignment.CenterVertically) {
        SText(label, Modifier.width(56.dp))
        Slider(value.coerceIn(range.start, range.endInclusive), onChange, Modifier.weight(1f), valueRange = range, onValueChangeFinished = onDone,
            colors = SliderDefaults.colors(thumbColor = S_TEXT, activeTrackColor = S_PICK))
    }
}

/** MP3, OGG, M4A and the rest: the phone's own decoder to 16-bit PCM. */
private fun decodeFile(file: File): Sound {
    SoundLab.readWav(file.readBytes())?.let { return SoundLab.fit(it) }
    val ex = MediaExtractor()
    var codec: MediaCodec? = null
    try {
        ex.setDataSource(file.absolutePath)
        val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
            ?: error("there is no audio in this file")
        val format = ex.getTrackFormat(track)
        ex.selectTrack(track)
        val c = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        codec = c
        c.configure(format, null, null, 0)
        c.start()
        var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val out = ByteArrayOutputStream()
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var idle = 0
        while (idle < 300) {
            if (!inputDone) {
                val i = c.dequeueInputBuffer(10_000L)
                if (i >= 0) {
                    val n = ex.readSampleData(c.getInputBuffer(i)!!, 0)
                    if (n < 0) { c.queueInputBuffer(i, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                    else { c.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                }
            }
            val o = c.dequeueOutputBuffer(info, 10_000L)
            if (o >= 0) {
                idle = 0
                val buffer = c.getOutputBuffer(o)!!
                val chunk = ByteArray(info.size)
                buffer.position(info.offset)
                buffer.get(chunk)
                out.write(chunk)
                c.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                // enough for the longest sound that is kept
                if (out.size() > rate * channels * 2 * SoundLab.MAX_IMPORT_SECONDS) break
            } else if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                rate = c.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                channels = c.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else idle++
        }
        require(out.size() > 0) { "the phone could not decode it" }
        return SoundLab.fit(SoundLab.fromPcm16(out.toByteArray(), rate, channels))
    } finally {
        runCatching { codec?.stop() }
        codec?.release()
        ex.release()
    }
}

private fun decodeBytes(context: Context, bytes: ByteArray): Sound {
    val f = File(context.cacheDir, "soundlab_in.bin")
    f.writeBytes(bytes)
    return try { decodeFile(f) } finally { f.delete() }
}

@Composable
internal fun SoundLabDialog(pkg: String, pluginId: String, onChange: (String) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var editMode by remember { mutableStateOf(false) }
    var drawMode by remember { mutableStateOf(false) }
    var lastIdx by remember { mutableIntStateOf(-1) }
    var lastVal by remember { mutableFloatStateOf(0f) }
    var params by remember { mutableStateOf(SoundLab.preset("jump")) }
    var sound by remember { mutableStateOf(SoundLab.render(SoundLab.preset("jump"))) }
    var recipe by remember { mutableStateOf<SfxParams?>(SoundLab.preset("jump")) }
    var history by remember { mutableStateOf(listOf<Pair<Sound, SfxParams?>>()) }
    var name by remember { mutableStateOf("new_sound") }
    var opened by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf("") }
    var loop by remember { mutableStateOf(false) }
    var start by remember { mutableFloatStateOf(0f) }
    var end by remember { mutableFloatStateOf(1f) }
    var speed by remember { mutableFloatStateOf(1f) }
    var volume by remember { mutableFloatStateOf(1f) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    val files = remember(pkg) { runCatching { PluginPackage.list(pkg) }.getOrDefault(emptyList()) }
    val sounds = files.filter { it.path.substringAfterLast('.').lowercase() in listOf("wav", "mp3", "ogg", "m4a") }

    fun stop() { player?.release(); player = null }
    fun play(s: Sound) {
        stop()
        runCatching {
            val f = File(context.cacheDir, "soundlab_play.wav")
            f.writeBytes(SoundLab.wav(s))
            val m = MediaPlayer()
            player = m
            m.setDataSource(f.absolutePath)
            m.isLooping = loop
            m.prepare()
            m.start()
        }.onFailure { message = "Could not play: ${it.message}" }
    }
    fun show(s: Sound, r: SfxParams?) {
        history = (history + (sound to recipe)).takeLast(10)
        sound = s
        recipe = r
        start = 0f; end = 1f; speed = 1f; volume = 1f
    }
    fun generate(p: SfxParams) {
        params = p
        scope.launch {
            val s = withContext(Dispatchers.Default) { SoundLab.render(p) }
            // a later slider change wins
            if (params == p) { show(s, p); play(s) }
        }
    }
    fun change(op: String, amount: Float = 1f) {
        runCatching { SoundLab.edit(sound, op, amount, start, end) }
            .onSuccess { show(it, null) }
            .onFailure { message = it.message ?: it.toString() }
    }
    fun load(path: String, label: String, read: () -> Sound) {
        message = "Opening $label…"
        scope.launch {
            runCatching { withContext(Dispatchers.Default) { read() } }
                .onSuccess { s ->
                    val saved = runCatching { SfxParams.fromMap(MiniJson.parse(PluginPackage.read(pkg, McpSounds.recipePath(path))!!) as Map<*, *>) }.getOrNull()
                    show(s, saved)
                    if (saved != null) params = saved
                    name = label.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_-]"), "_").take(40)
                    opened = if (path.isEmpty()) null else path
                    editMode = saved == null
                    drawMode = saved?.type == "custom"
                    message = ""
                }
                .onFailure { message = "Could not open $label: ${it.message}" }
        }
    }
    fun save() {
        val clean = name.replace(Regex("[^A-Za-z0-9_-]"), "_").take(40)
        if (clean.isEmpty()) { message = "Type a name first"; return }
        val path = "sounds/$clean.wav"
        if (path != opened && files.any { it.path == path }) { message = "$path already exists: choose another name"; return }
        runCatching { McpSounds.put(pkg, path, sound, recipe) }
            .onSuccess {
                onChange(it)
                opened = path
                message = "Added $path. Save the project to keep it."
                ScriptHost.log(pluginId, "sound lab: saved $path")
            }
            .onFailure { message = it.message ?: it.toString() }
    }

    // the draw pad: a finger sets the points of one cycle of the wave; the sound is made again when the finger lifts
    fun paint(o: Offset, w: Float, h: Float, first: Boolean) {
        if (w <= 0f || h <= 0f) return
        val base = params.wave ?: SoundLab.shape("sine")
        val n = base.size
        val i = (o.x / w * n).toInt().coerceIn(0, n - 1)
        val v = (1f - 2f * o.y / h).coerceIn(-1f, 1f)
        val fresh = first || lastIdx !in 0 until n
        val a = if (fresh) i else lastIdx
        val from = if (fresh) v else lastVal
        val t = base.toMutableList()
        for (k in min(a, i)..max(a, i)) t[k] = if (i == a) v else from + (v - from) * ((k - a).toFloat() / (i - a))
        lastIdx = i
        lastVal = v
        params = params.copy(type = "custom", wave = t)
    }
    fun endStroke() { lastIdx = -1; generate(params) }
    fun reshape(wave: List<Float>) = generate(params.copy(type = "custom", wave = wave))

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) load("", uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':') ?: "imported") {
            val bytes = context.contentResolver.openInputStream(uri)!!.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    require(out.size() <= 12 * 1024 * 1024) { "the file is over 12 MB" }
                }
                out.toByteArray()
            }
            decodeBytes(context, bytes)
        }
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/wav")) { uri: Uri? ->
        if (uri != null) {
            runCatching { context.contentResolver.openOutputStream(uri)!!.use { it.write(SoundLab.wav(sound)) } }
                .onSuccess { message = "Exported" }
                .onFailure { message = "Could not export: ${it.message}" }
        }
    }
    DisposableEffect(Unit) { onDispose { player?.release(); player = null } }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = true, dismissOnClickOutside = false, decorFitsSystemWindows = false)
    ) {
        // 12.3.0 beta 25: the new Sound screen, made for a phone held upright; on with "New pages"
        if (context.getSharedPreferences("pocketlight_editor", Context.MODE_PRIVATE).getBoolean("newPages", false)) {
            var mine by remember { mutableStateOf(false) }
            var more by remember { mutableStateOf(false) }
            val done = { generate(params) }
            Column(Modifier.fillMaxSize().background(Color(0xFF11151C)).systemBarsPadding().imePadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Act(Icons.Rounded.Close, "Close") { onClose() }
                    Text("Sound", Modifier.weight(1f), color = Color.White, fontSize = 20.sp)
                    Act(Icons.Rounded.Save, "Save", main = true) { save() }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Act(Icons.Rounded.AutoAwesome, "Make", main = !editMode && !drawMode) { editMode = false; drawMode = false }
                    Act(Icons.Rounded.Gesture, "Draw", main = drawMode) {
                        editMode = false; drawMode = true
                        if (params.type != "custom") generate(SoundLab.preset("custom").copy(volume = params.volume))
                    }
                    Act(Icons.Rounded.ContentCut, "Cut", main = editMode) { editMode = true; drawMode = false }
                }
                Canvas(
                    Modifier.fillMaxWidth().height(if (drawMode) 180.dp else 100.dp).background(Color(0xFF1C232F), RoundedCornerShape(12.dp))
                        .pointerInput(drawMode) { if (drawMode) detectTapGestures { o -> paint(o, size.width.toFloat(), size.height.toFloat(), true); endStroke() } }
                        .pointerInput(drawMode) {
                            if (drawMode) detectDragGestures(
                                onDragStart = { o -> paint(o, size.width.toFloat(), size.height.toFloat(), true) },
                                onDrag = { c, _ -> c.consume(); paint(c.position, size.width.toFloat(), size.height.toFloat(), false) },
                                onDragEnd = { endStroke() },
                                onDragCancel = { endStroke() }
                            )
                        }
                ) {
                    // Draw shows one cycle of the wave, the other two show the whole sound
                    val wave = params.wave ?: SoundLab.shape("sine")
                    val d = sound.data
                    val columns = max(1, (size.width / 4f).toInt())
                    for (c in 0 until columns) {
                        val x = c * 4f + 2f
                        var top: Float
                        var bottom: Float
                        if (drawMode) {
                            val v = wave[(c * wave.size / columns).coerceIn(0, wave.size - 1)]
                            top = (1f - v) / 2f * size.height
                            bottom = size.height / 2f
                        } else {
                            var m = 0f
                            var i = (c.toLong() * d.size / columns).toInt()
                            val to = ((c + 1L) * d.size / columns).toInt()
                            while (i < to) { m = max(m, abs(d[i])); i += 4 }
                            top = size.height / 2f - max(1f, m * size.height / 2f)
                            bottom = size.height - top
                        }
                        val inside = !editMode || (c.toFloat() / columns in start..end)
                        drawLine(if (inside) Color(0xFF3B82F6) else Color(0xFF59616E), Offset(x, top), Offset(x, bottom), strokeWidth = 3f)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Act(Icons.Rounded.PlayArrow, "Play", main = true) { play(sound) }
                    Act(Icons.Rounded.Stop, "Stop") { stop() }
                    Act(Icons.Rounded.LibraryMusic, "My sounds", main = mine) { mine = !mine }
                }
                if (message.isNotEmpty()) Text(message, color = Color(0xFF9AA6B8), fontSize = 13.sp)
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (mine) {
                        Act(Icons.Rounded.FileOpen, "Import from phone") { importer.launch(arrayOf("audio/*")) }
                        Act(Icons.Rounded.FileDownload, "Export to phone") { exporter.launch("${name.ifBlank { "sound" }}.wav") }
                        for (e in sounds) Act(Icons.Rounded.MusicNote, e.path.substringAfterLast('/'), main = e.path == opened) {
                            val bytes = PluginPackage.bytes(pkg, e.path)
                            if (bytes == null) message = "This big file is kept on disk. Use Import to open a copy."
                            else { load(e.path, e.path.substringAfterLast('/')) { decodeBytes(context, bytes) }; mine = false }
                        }
                    } else if (editMode) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Act(Icons.Rounded.ContentCut, "Trim") { change("trim") }
                            Act(Icons.Rounded.TrendingUp, "Fade in") { change("fade_in") }
                            Act(Icons.Rounded.TrendingDown, "Fade out") { change("fade_out") }
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Act(Icons.Rounded.SwapHoriz, "Reverse") { change("reverse") }
                            Act(Icons.Rounded.GraphicEq, "Echo") { change("echo") }
                            Act(Icons.Rounded.VolumeUp, "Make loud") { change("normalize") }
                            Act(Icons.Rounded.Undo, "Undo") {
                                history.lastOrNull()?.let { sound = it.first; recipe = it.second; it.second?.let { v -> params = v }; history = history.dropLast(1) }
                            }
                        }
                        NextSlider("Cut from", start, 0f..1f) { start = it.coerceAtMost(end - 0.01f) }
                        NextSlider("Cut to", end, 0f..1f) { end = it.coerceAtLeast(start + 0.01f) }
                        NextSlider("Speed", speed, 0.5f..2f) { speed = it }
                        Act(Icons.Rounded.Speed, "Apply speed") { change("speed", speed) }
                        NextSlider("Volume", volume, 0f..2f) { volume = it }
                        Act(Icons.Rounded.VolumeUp, "Apply volume") { change("volume", volume) }
                    } else {
                        if (!drawMode) SoundLab.TYPES.chunked(3).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                for (t in row) Act(Icons.Rounded.MusicNote, t.replaceFirstChar { it.uppercase() }, main = params.type == t) { generate(SoundLab.preset(t)) }
                            }
                        } else Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (shape in SoundLab.SHAPES) Act(Icons.Rounded.GraphicEq, shape.replaceFirstChar { it.uppercase() }) { reshape(SoundLab.shape(shape)) }
                        }
                        Act(Icons.Rounded.Casino, "Surprise me") { generate(SoundLab.random(params.type).copy(wave = params.wave, sweep = params.sweep)) }
                        NextSlider("Length", params.length, 0.02f..3f, done) { params = params.copy(length = it) }
                        NextSlider("Pitch (low to high)", params.pitch, 0f..1f, done) { params = params.copy(pitch = it) }
                        NextSlider("Volume", params.volume, 0f..1f, done) { params = params.copy(volume = it) }
                        Act(Icons.Rounded.Tune, if (more) "Less" else "More") { more = !more }
                        if (more) {
                            NextSlider("Punch", params.punch, 0f..1f, done) { params = params.copy(punch = it) }
                            NextSlider("Noise", params.noise, 0f..(if (params.type == "whoosh") SoundLab.WHOOSH_NOISE_MAX else SoundLab.NOISE_MAX), done) { params = params.copy(noise = it) }
                            NextSlider("Fade", params.decay, 0f..1f, done) { params = params.copy(decay = it) }
                        }
                    }
                    Text("Name", color = Color.White, fontSize = 13.sp)
                    Box1(name, "Type a name", Modifier.fillMaxWidth()) { name = it.take(40) }
                }
            }
            return@Dialog
        }
        Column(Modifier.fillMaxSize().background(S_BACK).systemBarsPadding().imePadding(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                Modifier.fillMaxWidth().height(38.dp).background(S_PANEL).horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                SBtn("Close") { onClose() }
                SText("Sound Lab")
                SBtn(uiL("SFX maker", "Эффекты"), !editMode && !drawMode) { editMode = false; drawMode = false }
                SBtn(uiL("Draw wave", "Рисовать волну"), drawMode) {
                    editMode = false
                    drawMode = true
                    if (params.type != "custom") generate(SoundLab.preset("custom").copy(volume = params.volume))
                }
                SBtn(uiL("Edit wave", "Правка"), editMode) { editMode = true; drawMode = false }
                Spacer(Modifier.width(8.dp))
                SBtn(uiL("Play", "Играть"), true) { play(sound) }
                SBtn(uiL("Stop", "Стоп")) { stop() }
                SBtn(uiL("Loop", "Повтор"), loop) { loop = !loop; player?.isLooping = loop }
                SBtn(uiL("Import", "Импорт")) { importer.launch(arrayOf("audio/*")) }
                SBtn(uiL("Export WAV", "Экспорт WAV")) { exporter.launch("${name.ifBlank { "sound" }}.wav") }
                SBtn(uiL("Save", "Сохранить"), true) { save() }
            }
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Column(Modifier.width(140.dp).fillMaxHeight().background(S_PANEL).verticalScroll(rememberScrollState()).padding(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    SBtn("+ " + uiL("New sound", "Новый звук")) {
                        opened = null
                        name = "new_sound"
                        editMode = false
                        generate(SoundLab.preset(params.type))
                    }
                    for (e in sounds) {
                        SText(
                            e.path.substringAfterLast('/'),
                            Modifier.fillMaxWidth().background(if (e.path == opened) S_PICK else Color.Transparent).clickable {
                                val bytes = PluginPackage.bytes(pkg, e.path)
                                if (bytes == null) message = "This big file is kept on disk. Use Import to open a copy."
                                else load(e.path, e.path.substringAfterLast('/')) { decodeBytes(context, bytes) }
                                Unit
                            }.padding(6.dp)
                        )
                    }
                }
                Column(Modifier.weight(1f).fillMaxHeight().background(S_VIEW)) {
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (editMode) {
                            SBtn(uiL("Trim", "Обрезать")) { change("trim") }
                            SBtn(uiL("Fade in", "Нарастание")) { change("fade_in") }
                            SBtn(uiL("Fade out", "Затухание")) { change("fade_out") }
                            SBtn(uiL("Reverse", "Реверс")) { change("reverse") }
                            SBtn(uiL("Echo", "Эхо")) { change("echo") }
                            SBtn(uiL("Normalize", "Нормализовать")) { change("normalize") }
                            SBtn(uiL("Undo", "Отменить")) {
                                history.lastOrNull()?.let { sound = it.first; recipe = it.second; it.second?.let { p -> params = p }; history = history.dropLast(1) }
                            }
                        } else if (drawMode) {
                            for (shape in SoundLab.SHAPES) {
                                val label = when (shape) {
                                    "sine" -> uiL("Sine", "Синус")
                                    "square" -> uiL("Square", "Квадрат")
                                    "saw" -> uiL("Saw", "Пила")
                                    "triangle" -> uiL("Triangle", "Треугольник")
                                    else -> uiL("Pulse", "Импульс")
                                }
                                SBtn(label) { reshape(SoundLab.shape(shape)) }
                            }
                            SBtn(uiL("Random", "Случайно")) { reshape(SoundLab.randomWave()) }
                            SBtn(uiL("Smooth", "Сгладить")) {
                                val w = params.wave ?: SoundLab.shape("sine")
                                val n = w.size
                                reshape(List(n) { (w[(it - 1 + n) % n] + 2f * w[it] + w[(it + 1) % n]) / 4f })
                            }
                            SBtn(uiL("Flip", "Перевернуть")) { reshape((params.wave ?: SoundLab.shape("sine")).map { -it }) }
                        } else {
                            for (t in SoundLab.TYPES) SBtn(t.replaceFirstChar { it.uppercase() }, params.type == t) { generate(SoundLab.preset(t)) }
                        }
                    }
                    if (drawMode) {
                        val wave = params.wave ?: SoundLab.shape("sine")
                        Canvas(
                            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp).background(Color(0xFF202020))
                                .pointerInput(Unit) { detectTapGestures { o -> paint(o, size.width.toFloat(), size.height.toFloat(), true); endStroke() } }
                                .pointerInput(Unit) {
                                    detectDragGestures(
                                        onDragStart = { o -> paint(o, size.width.toFloat(), size.height.toFloat(), true) },
                                        onDrag = { change, _ -> change.consume(); paint(change.position, size.width.toFloat(), size.height.toFloat(), false) },
                                        onDragEnd = { endStroke() },
                                        onDragCancel = { endStroke() }
                                    )
                                }
                        ) {
                            drawLine(Color(0xFF555555), Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), strokeWidth = 1f)
                            for (i in 0 until wave.size - 1) {
                                drawLine(
                                    S_WAVE,
                                    Offset((i + 0.5f) / wave.size * size.width, (1f - wave[i].coerceIn(-1f, 1f)) / 2f * size.height),
                                    Offset((i + 1.5f) / wave.size * size.width, (1f - wave[i + 1].coerceIn(-1f, 1f)) / 2f * size.height),
                                    strokeWidth = 3f
                                )
                            }
                        }
                    }
                    Canvas(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp)) {
                        val d = sound.data
                        val columns = max(1, (size.width / 3f).toInt())
                        for (c in 0 until columns) {
                            var m = 0f
                            var i = (c.toLong() * d.size / columns).toInt()
                            val to = ((c + 1L) * d.size / columns).toInt()
                            while (i < to) { m = max(m, abs(d[i])); i += 4 }
                            val x = c * 3f + 1f
                            val h = max(1f, m * size.height / 2f)
                            val inside = !editMode || (c.toFloat() / columns in start..end)
                            drawLine(if (inside) S_WAVE else Color(0xFF6A6A6A), Offset(x, size.height / 2f - h), Offset(x, size.height / 2f + h), strokeWidth = 2f)
                        }
                    }
                    SText(String.format(java.util.Locale.US, "%.2f s · %d Hz mono", sound.seconds, sound.rate), Modifier.padding(6.dp))
                }
                Column(Modifier.width(220.dp).fillMaxHeight().background(S_PANEL).verticalScroll(rememberScrollState()).padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SText(uiL("Name", "Имя"))
                    BasicTextField(
                        name, { name = it.take(40) }, singleLine = true, textStyle = TextStyle(color = S_TEXT, fontSize = 12.sp), cursorBrush = SolidColor(S_TEXT),
                        modifier = Modifier.fillMaxWidth().background(Color(0xFF2A2A2A), RoundedCornerShape(3.dp)).padding(6.dp)
                    )
                    if (editMode) {
                        SSlider(uiL("Start", "Начало"), start, 0f..1f, { start = it.coerceAtMost(end - 0.01f) })
                        SSlider(uiL("End", "Конец"), end, 0f..1f, { end = it.coerceAtLeast(start + 0.01f) })
                        SSlider(uiL("Speed", "Скорость"), speed, 0.5f..2f, { speed = it })
                        SBtn(uiL("Apply speed", "Применить скорость")) { change("speed", speed) }
                        SSlider(uiL("Volume", "Громкость"), volume, 0f..2f, { volume = it })
                        SBtn(uiL("Apply volume", "Применить громкость")) { change("volume", volume) }
                    } else {
                        val done = { generate(params) }
                        if (drawMode) SText(uiL("Draw one cycle with a finger", "Нарисуйте один период пальцем"))
                        SSlider(uiL("Length", "Длина"), params.length, 0.02f..3f, { params = params.copy(length = it) }, done)
                        SSlider(uiL("Pitch", "Тон"), params.pitch, 0f..1f, { params = params.copy(pitch = it) }, done)
                        if (drawMode) SSlider(uiL("Sweep", "Сдвиг"), params.sweep, -1f..1f, { params = params.copy(sweep = it) }, done)
                        SSlider(uiL("Punch", "Удар"), params.punch, 0f..1f, { params = params.copy(punch = it) }, done)
                        SSlider(uiL("Noise", "Шум"), params.noise, 0f..(if (params.type == "whoosh") SoundLab.WHOOSH_NOISE_MAX else SoundLab.NOISE_MAX), { params = params.copy(noise = it) }, done)
                        SSlider(uiL("Decay", "Спад"), params.decay, 0f..1f, { params = params.copy(decay = it) }, done)
                        SSlider(uiL("Volume", "Громкость"), params.volume, 0f..1f, { params = params.copy(volume = it) }, done)
                        SBtn(uiL("Randomize", "Случайно"), true) { generate(SoundLab.random(params.type).copy(wave = params.wave, sweep = params.sweep)) }
                    }
                }
            }
            SText(message, Modifier.fillMaxWidth().background(S_PANEL).padding(horizontal = 8.dp, vertical = 4.dp))
        }
    }
}
