@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.expressive.keyboard

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File

/** A sound and a vibration of its own for any key. */
internal object KeySoundFx {
    private const val PREFS = "key_fx"
    private const val PREFIX = "keyfx_"
    private const val MAX_BYTES = 1024 * 1024
    var sounds by mutableStateOf<Set<String>>(emptySet())
        private set
    var vibes by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    private var loaded = false
    private var pool: SoundPool? = null
    private val ids = HashMap<String, Int>()
    private val main = Handler(Looper.getMainLooper())
    private val worker by lazy { Handler(HandlerThread("keyfx").also { it.start() }.looper) }

    private fun hex(id: String) = id.toByteArray().joinToString("") { "%02x".format(it) }
    private fun unhex(s: String) = String(ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() })
    private fun file(context: Context, id: String) = File(context.filesDir, PREFIX + hex(id) + ".ogg")

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val app = context.applicationContext
        vibes = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()
        val found = app.filesDir.listFiles()?.filter { it.name.startsWith(PREFIX) }.orEmpty()
        sounds = found.map { unhex(it.name.removePrefix(PREFIX).removeSuffix(".ogg")) }.toSet()
        found.forEach { register(unhex(it.name.removePrefix(PREFIX).removeSuffix(".ogg")), it) }
    }

    private fun register(id: String, f: File) {
        val p = pool ?: SoundPool.Builder().setMaxStreams(4).setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build()
        ).build().also { pool = it }
        ids.remove(id)?.let { p.unload(it) }
        ids[id] = p.load(f.path, 1)
    }

    fun hasSound(id: String) = id in sounds

    fun play(id: String, volume: Float) {
        val p = pool ?: return
        val sound = ids[id] ?: return
        worker.post { p.play(sound, volume, volume, 1, 0, 1f) }
    }

    fun buzz(context: Context, level: String) {
        val (ms, amp) = when (level) {
            "LIGHT" -> 10L to 70
            "MEDIUM" -> 18L to 160
            "STRONG" -> 35L to 255
            else -> return
        }
        @Suppress("DEPRECATION")
        val v = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        worker.post { if (Build.VERSION.SDK_INT >= 26) runCatching { v.vibrate(VibrationEffect.createOneShot(ms, amp)) } }
    }

    fun setVibe(context: Context, id: String, level: String?) {
        val e = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        if (level == null) e.remove(id) else e.putString(id, level)
        e.apply()
        vibes = if (level == null) vibes - id else vibes + (id to level)
    }

    fun importSound(context: Context, uri: Uri, id: String, done: (Boolean) -> Unit) {
        val app = context.applicationContext
        Thread {
            val ok = runCatching {
                val bytes = app.contentResolver.openInputStream(uri)!!.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        require(out.size() <= MAX_BYTES)
                    }
                    out.toByteArray()
                }
                file(app, id).writeBytes(bytes)
            }.isSuccess
            main.post {
                if (ok) { register(id, file(app, id)); sounds = sounds + id }
                done(ok)
            }
        }.start()
    }

    fun removeSound(context: Context, id: String) {
        file(context, id).delete()
        ids.remove(id)?.let { pool?.unload(it) }
        sounds = sounds - id
    }
}

/** Every key of every enabled language and symbol page. Tap one to give it a picture, sound or vibration. */
@Composable
internal fun KeyPickerCard(settings: KeyboardSettings) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { KeySoundFx.load(context) }
    val languages = remember(settings.languages, Languages.extra) { Languages.enabled(settings) }
    var langIndex by rememberSaveable { mutableIntStateOf(0) }
    var page by rememberSaveable { mutableIntStateOf(0) }
    var open by rememberSaveable { mutableStateOf("") }
    var target by rememberSaveable { mutableStateOf("") }
    val lang = languages.getOrElse(langIndex) { languages.first() }
    val rows = remember(lang, page, settings.userLayouts) {
        KeyboardLayouts.rows(
            lang, page, true, settings.showGlobeKey, settings.showEmojiKey, settings.punctuationKeys,
            languages.map { it.label }, settings.spaceLeftKey, settings.spaceRightKey, settings.userLayoutMap,
            settings.emojiKeyWidth, settings.emojiKeyPos
        )
    }
    fun failed(ok: Boolean) {
        if (!ok) Toast.makeText(context, tr("Не удалось открыть файл"), Toast.LENGTH_LONG).show()
    }
    val picture = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) KeyArt.import(context, uri, target) { failed(it) }
    }
    val sound = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) KeySoundFx.importSound(context, uri, target) { failed(it) }
    }
    GroupItem(onClick = null) {
        Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(tr("Нажмите клавишу: картинка, звук и вибрация"), Modifier.padding(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                languages.forEachIndexed { i, l -> FilterChip(selected = i == langIndex, onClick = { langIndex = i }, label = { Text(l.label) }) }
                listOf("ABC", "?123", "=\\<").forEachIndexed { i, n -> FilterChip(selected = page == i, onClick = { page = i }, label = { Text(n) }) }
            }
            rows.forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    row.keys.forEach { key ->
                        if (key.type == KeyType.SPACER) Spacer(Modifier.weight(key.weight))
                        else {
                            val id = KeyArt.id(key)
                            val img: ImageBitmap? = KeyArt.pictures[id]
                            val marked = KeySoundFx.hasSound(id) || id in KeySoundFx.vibes
                            Box(
                                Modifier.weight(key.weight).height(44.dp).clip(RoundedCornerShape(8.dp))
                                    .background(if (marked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer)
                                    .clickable { open = id },
                                contentAlignment = Alignment.Center
                            ) {
                                if (img != null) androidx.compose.foundation.Image(img, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop, alpha = 0.6f)
                                Text(keyName(key), maxLines = 1, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }
    }
    if (open.isNotEmpty()) {
        val id = open
        AlertDialog(
            onDismissRequest = { open = "" },
            confirmButton = { TextButton(onClick = { open = "" }) { Text(tr("Готово")) } },
            title = { Text(id) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { target = id; picture.launch("image/*") }) { Text(tr("Выбрать картинку")) }
                    if (id in KeyArt.pictures) TextButton(onClick = { KeyArt.remove(context, id) }) { Text(tr("Убрать картинку")) }
                    Button(onClick = { target = id; sound.launch("audio/*") }) { Text(tr("Выбрать звук")) }
                    if (KeySoundFx.hasSound(id)) Row {
                        TextButton(onClick = { KeySoundFx.play(id, settings.soundVolume) }) { Text(tr("Прослушать")) }
                        TextButton(onClick = { KeySoundFx.removeSound(context, id) }) { Text(tr("Убрать звук")) }
                    }
                    Text(tr("Вибрация"))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf<Pair<String?, String>>(null to "Как обычно", "OFF" to "Выкл", "LIGHT" to "Слабая", "MEDIUM" to "Средняя", "STRONG" to "Сильная").forEach { (v, n) ->
                            FilterChip(
                                selected = KeySoundFx.vibes[id] == v,
                                onClick = { KeySoundFx.setVibe(context, id, v); if (v != null) KeySoundFx.buzz(context, v) },
                                label = { Text(tr(n)) }
                            )
                        }
                    }
                }
            }
        )
    }
}

private fun keyName(key: KeyModel): String = when (key.type) {
    KeyType.CHARACTER -> key.label
    KeyType.SHIFT -> "⇧"
    KeyType.BACKSPACE -> "⌫"
    KeyType.SPACE -> "␣"
    KeyType.ENTER -> "↵"
    KeyType.GLOBE -> "🌐"
    KeyType.STICKERS -> "☺"
    else -> key.label
}
