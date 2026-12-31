package com.expressive.keyboard

import android.media.MediaPlayer
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/*
 * 12.2.0 beta 65, PocketLight Voice Acting: the panel. The Voice button of the Studio toolbar opens it.
 *
 * The MCP sends a line and a delivery note (McpVoiceTools.kt, VoiceActing.kt); the user holds the red button and says it in their own
 * voice (a quick tap starts a take and a second tap ends it). The take waits in memory: Play, Retake or Keep. Keep saves it as
 * sounds/voice/NAME.wav in the project through [onKeep], which returns null when it worked or the reason it did not.
 * Colours are the approved concept's (dark, red accent); they are the five V_ constants below.
 */

private val V_BG = Color(0xFF0A0B0C)
private val V_CARD = Color(0xFF181B1F)
private val V_RED = Color(0xFFC53A26)
private val V_TEXT = Color(0xFFE8E6E1)
private val V_MUTED = Color(0xFFA3A8AE)
private val V_LINE = Color(0xFF2A2E33)

@Composable
private fun VoiceWave(values: FloatArray, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val mid = size.height / 2f
        drawLine(V_LINE, Offset(0f, mid), Offset(size.width, mid), strokeWidth = 2f)
        val n = values.size
        if (n == 0) return@Canvas
        val step = size.width / max(1, n - 1).toFloat()
        for (i in 0 until n) {
            // the root makes a quiet voice still show
            val h = sqrt(values[i].coerceIn(0f, 1f)) * mid
            val x = i * step
            drawLine(color, Offset(x, mid - h), Offset(x, mid + h), strokeWidth = 3f, cap = StrokeCap.Round)
        }
    }
}

private fun peaksOf(s: Sound?, bars: Int): FloatArray {
    if (s == null || s.data.isEmpty()) return FloatArray(0)
    val n = s.data.size
    return FloatArray(bars) { b ->
        var m = 0f
        val from = (b.toLong() * n / bars).toInt()
        val to = max(from + 1, ((b + 1L) * n / bars).toInt()).coerceAtMost(n)
        for (i in from until to) m = max(m, abs(s.data[i]))
        m
    }
}

@Composable
private fun VoiceButton(label: String, icon: ImageVector?, filled: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        modifier.height(40.dp).clip(RoundedCornerShape(20.dp))
            .background(if (filled) V_RED else V_CARD)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(18.dp), tint = if (enabled) V_TEXT else V_MUTED)
        Text(label, color = if (enabled) V_TEXT else V_MUTED, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun VoiceLabel(text: String) = Text(text, color = V_MUTED, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp, maxLines = 1)

private fun levelText(level: String): String = when (level) {
    "Silent" -> uiL("Silent", "Тишина")
    "Clipping" -> uiL("Clipping", "Перегруз")
    "Very quiet" -> uiL("Very quiet", "Очень тихо")
    "Quiet" -> uiL("Quiet", "Тихо")
    else -> uiL("Good", "Хорошо")
}

private fun levelAdvice(level: String): String = when (level) {
    "Silent" -> uiL("Nothing was picked up. Check that the microphone is not covered, then retake.", "Ничего не записалось. Проверьте, что микрофон не закрыт, и запишите ещё раз.")
    "Clipping" -> uiL("The take is too loud and may crackle. Step back from the mic or speak softer, then retake.", "Запись слишком громкая и может трещать. Отодвиньтесь от микрофона или говорите тише и запишите ещё раз.")
    "Very quiet" -> uiL("Very quiet: it may be hard to hear in the game. Move closer to the mic, or keep it if that whisper is what you want.", "Очень тихо: в игре может быть плохо слышно. Подойдите ближе к микрофону или оставьте, если нужен именно шёпот.")
    "Quiet" -> uiL("A bit quiet. Move closer to the mic if you did not mean to whisper.", "Тише обычного. Подойдите ближе к микрофону, если не хотели шептать.")
    else -> ""
}

/** [onKeep] saves the WAV of a take into the project (path, bytes) and returns null, or the reason it could not. */
@Composable
internal fun VoiceActingDialog(project: String, onKeep: suspend (String, ByteArray) -> String?, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        val l: () -> Unit = { tick++ }
        VoiceDirector.listen(l)
        onDispose { VoiceDirector.unlisten(l) }
    }
    val all = remember(tick) { VoiceDirector.lines(project) }
    val line = remember(tick) { VoiceDirector.current(project) }

    val recorder = remember { VoiceRecorder() }
    var recording by remember { mutableStateOf(false) }
    var latched by remember { mutableStateOf(false) }
    var takingId by remember { mutableIntStateOf(-1) }
    var elapsed by remember { mutableLongStateOf(0L) }
    var levels by remember { mutableStateOf(FloatArray(0)) }
    var message by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember { mutableStateOf(false) }

    val micAsk = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        message = if (ok) uiL("Microphone allowed. Hold the red button and speak.", "Микрофон разрешён. Удерживайте красную кнопку и говорите.")
        else uiL("The microphone is off. Allow it for this app in the phone's settings to record.", "Микрофон выключен. Разрешите его для приложения в настройках телефона.")
    }
    fun hasMic() = ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED

    fun stopPlayer() {
        runCatching { player?.release() }
        player = null
        playing = false
    }

    fun cancelTake() {
        if (recording) recorder.cancel()
        recording = false
        latched = false
        levels = FloatArray(0)
        elapsed = 0L
    }

    fun finish() {
        if (!recording) return
        val id = takingId
        val s = recorder.stop()
        recording = false
        latched = false
        levels = FloatArray(0)
        if (s == null || s.seconds < VoiceDirector.MIN_TAKE_SECONDS) {
            message = uiL("Too short. Hold the button the whole time you speak.", "Слишком коротко. Удерживайте кнопку, пока говорите.")
        } else {
            VoiceDirector.drafted(id, s)
            message = if (s.seconds >= VoiceDirector.MAX_TAKE_SECONDS - 0.1f)
                uiL("The take was cut at ${VoiceDirector.MAX_TAKE_SECONDS} s.", "Запись обрезана на ${VoiceDirector.MAX_TAKE_SECONDS} с.") else ""
        }
    }

    fun begin(id: Int) {
        if (recording || saving) return
        if (!hasMic()) {
            micAsk.launch(android.Manifest.permission.RECORD_AUDIO)
            return
        }
        stopPlayer()
        message = ""
        levels = FloatArray(0)
        elapsed = 0L
        val err = recorder.start(
            onLevel = { l ->
                val next = levels + l
                levels = if (next.size > 60) next.copyOfRange(next.size - 60, next.size) else next
                elapsed = recorder.elapsedMs()
            },
            onFull = { scope.launch { finish() } }
        )
        if (err != null) {
            message = err
            return
        }
        takingId = id
        recording = true
        latched = false
    }

    fun play(s: Sound) {
        stopPlayer()
        runCatching {
            val f = File(context.cacheDir, "voice_play.wav")
            f.writeBytes(SoundLab.wav(s))
            val m = MediaPlayer()
            player = m
            m.setDataSource(f.absolutePath)
            m.setOnCompletionListener { playing = false }
            m.prepare()
            m.start()
            playing = true
        }.onFailure { message = uiL("Could not play: ", "Не удалось воспроизвести: ") + (it.message ?: "") }
    }

    fun keep(l: VoiceDirector.Line) {
        val s = VoiceDirector.draft(l.id) ?: return
        if (saving) return
        saving = true
        message = ""
        stopPlayer()
        scope.launch {
            val wav = withContext(Dispatchers.Default) { SoundLab.wav(SoundLab.fit(s)) }
            val err = onKeep(l.path, wav)
            saving = false
            if (err != null) message = uiL("Not saved: ", "Не сохранено: ") + err else VoiceDirector.kept(l.id)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            recorder.cancel()
            runCatching { player?.release() }
        }
    }
    // a line that goes away while it is being recorded (the MCP cleared the list) throws the take away
    LaunchedEffect(line?.id) {
        if (recording && takingId != line?.id) cancelTake()
        stopPlayer()
    }

    Dialog(
        onDismissRequest = { cancelTake(); onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = true, dismissOnClickOutside = false, decorFitsSystemWindows = false)
    ) {
        if (newPagesOn(context)) {
            Column(Modifier.fillMaxSize().background(NextBack).systemBarsPadding().padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Acts {
                    Act(Icons.Rounded.Close, "Close") { cancelTake(); onClose() }
                    Text("Voice  " + all.count { it.status == VoiceDirector.Status.KEPT } + " of " + all.size + " kept", color = Color.White, fontSize = 18.sp)
                }
                Column(Modifier.weight(1f).fillMaxWidth().background(NextCard, RoundedCornerShape(18.dp)).verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (line == null) Text(if (all.isEmpty()) "No line yet. Ask your AI to send one with voice_line." else "All lines are done.", color = Color.White, fontSize = 22.sp)
                    else {
                        Text("Say this:", color = Color(0xFF9AA6B8), fontSize = 13.sp)
                        Text(line.text, color = Color.White, fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold)
                        if (line.note.isNotEmpty()) Text("How: " + line.note, color = Color.White, fontSize = 16.sp)
                        if (line.feedback.isNotEmpty()) Text("AI said: " + line.feedback, color = Color.White, fontSize = 16.sp)
                        if (line.status == VoiceDirector.Status.DRAFT) Text(levelAdvice(line.stats?.level ?: ""), color = Color(0xFF9AA6B8), fontSize = 14.sp)
                    }
                }
                if (message.isNotEmpty()) Text(message, color = Color(0xFFFF7A7A), fontSize = 13.sp)
                if (line != null && line.status == VoiceDirector.Status.WAITING) {
                    val lineId by rememberUpdatedState(line.id)
                    if (recording) VoiceWave(levels, V_RED, Modifier.fillMaxWidth().height(56.dp))
                    Box(
                        Modifier.size(104.dp).clip(RoundedCornerShape(52.dp)).background(V_RED).pointerInput(Unit) {
                            detectTapGestures(onPress = {
                                if (recording && latched) finish()
                                else if (!recording) {
                                    begin(lineId)
                                    if (recording) {
                                        val t0 = SystemClock.uptimeMillis()
                                        tryAwaitRelease()
                                        if (recording && !latched) { if (SystemClock.uptimeMillis() - t0 < 350L) latched = true else finish() }
                                    }
                                }
                            })
                        },
                        contentAlignment = Alignment.Center
                    ) { Icon(if (recording) Icons.Rounded.Stop else Icons.Rounded.Mic, "Record", Modifier.size(48.dp), tint = Color.White) }
                    Text(if (recording) "Tap or let go to stop" else "Hold and speak", color = Color.White, fontSize = 15.sp)
                    if (recording) Act(Icons.Rounded.Delete, "Cancel") { cancelTake() }
                    else Act(Icons.Rounded.SkipNext, "Skip line") { VoiceDirector.skip(line.id) }
                } else if (line != null) {
                    val draft = VoiceDirector.draft(line.id)
                    Acts {
                        Act(if (playing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, if (playing) "Stop" else "Listen", enabled = draft != null) { if (playing) stopPlayer() else if (draft != null) play(draft) }
                        Act(Icons.Rounded.Replay, "Again", enabled = !saving) { stopPlayer(); VoiceDirector.retake(line.id) }
                        Act(Icons.Rounded.Check, "Keep", main = true, enabled = draft != null && !saving) { keep(line) }
                    }
                }
            }
            return@Dialog
        }
        Column(
            Modifier.fillMaxSize().background(V_BG).systemBarsPadding().padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val finished = all.count { it.status == VoiceDirector.Status.KEPT || it.status == VoiceDirector.Status.SKIPPED }
            val kept = all.count { it.status == VoiceDirector.Status.KEPT }
            Row(Modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.size(32.dp).clip(RoundedCornerShape(16.dp)).background(V_CARD).clickable { cancelTake(); onClose() },
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Rounded.Close, uiL("Close", "Закрыть"), Modifier.size(18.dp), tint = V_TEXT) }
                Text(uiL("Voice Acting", "Озвучка"), color = V_TEXT, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(V_LINE)) {
                    if (all.isNotEmpty() && finished > 0) Box(Modifier.fillMaxHeight().fillMaxWidth(finished.toFloat() / all.size).background(V_RED))
                }
                val chip = when {
                    recording -> uiL("Recording", "Запись")
                    line == null -> uiL("Waiting for the MCP", "Ждём MCP")
                    line.status == VoiceDirector.Status.DRAFT -> uiL("Take ${line.takes}", "Дубль ${line.takes}")
                    else -> uiL("Line from the MCP", "Реплика от MCP")
                }
                Text(
                    chip, color = V_TEXT, fontSize = 12.sp, maxLines = 1,
                    modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(V_CARD).padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }

            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // left: the line and the notes
                Column(
                    Modifier.weight(1.1f).fillMaxHeight().clip(RoundedCornerShape(18.dp)).background(V_CARD).verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (line == null) {
                        if (all.isEmpty()) {
                            VoiceLabel(uiL("NO LINE YET", "РЕПЛИКИ ПОКА НЕТ"))
                            Text(uiL("Waiting for your director", "Ждём режиссёра"), color = V_TEXT, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                            Text(
                                uiL(
                                    "Ask your AI over MCP to send a line (the voice_line tool). The words and the delivery note show up here, and you say them in your own voice.",
                                    "Попросите ИИ по MCP прислать реплику (инструмент voice_line). Слова и пометка о подаче появятся здесь, а вы произнесёте их своим голосом."
                                ),
                                color = V_MUTED, fontSize = 14.sp
                            )
                        } else {
                            VoiceLabel(uiL("ALL LINES DONE", "ВСЕ РЕПЛИКИ ГОТОВЫ"))
                            Text(uiL("$kept of ${all.size} kept", "Сохранено $kept из ${all.size}"), color = V_TEXT, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                            Text(
                                uiL("The takes are in this project's sounds/voice folder. Play one in a game with kb.playAudio.", "Дубли лежат в папке sounds/voice проекта. В игре их проигрывает kb.playAudio."),
                                color = V_MUTED, fontSize = 14.sp
                            )
                        }
                    } else {
                        val review = line.status == VoiceDirector.Status.DRAFT
                        val position = all.indexOfFirst { it.id == line.id } + 1
                        VoiceLabel(if (review) uiL("YOUR TAKE", "ВАШ ДУБЛЬ") else uiL("LINE $position OF ${all.size}", "РЕПЛИКА $position ИЗ ${all.size}"))
                        val size = when {
                            review -> 24.sp
                            line.text.length > 90 -> 20.sp
                            line.text.length > 40 -> 26.sp
                            else -> 40.sp
                        }
                        Text("\u201C${line.text}\u201D", color = V_TEXT, fontSize = size, fontWeight = FontWeight.Bold)
                        if (line.note.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            VoiceLabel(uiL("DIRECTOR NOTE", "ПОМЕТКА РЕЖИССЁРА"))
                            Text(line.note, color = V_TEXT, fontSize = 16.sp)
                        }
                        if (line.feedback.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            VoiceLabel(uiL("MCP FEEDBACK", "ОТЗЫВ MCP"))
                            Text(line.feedback, color = V_TEXT, fontSize = 16.sp)
                            if (line.retake) Text(uiL("The MCP suggests another take.", "MCP предлагает ещё один дубль."), color = V_RED, fontSize = 13.sp)
                        }
                        val advice = if (review) levelAdvice(line.stats?.level ?: "") else ""
                        if (advice.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            VoiceLabel(uiL("MEASURED, NOT HEARD", "ИЗМЕРЕНО, НЕ НА СЛУХ"))
                            Text(advice, color = V_MUTED, fontSize = 13.sp)
                        }
                    }
                }

                // right: the controls
                Column(
                    Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)
                ) {
                    if (line == null) {
                        Icon(Icons.Rounded.Mic, null, Modifier.size(44.dp), tint = V_LINE)
                        Text(
                            if (all.isEmpty()) uiL("Nothing to record yet", "Пока нечего записывать") else uiL("Nothing left to record", "Записывать больше нечего"),
                            color = V_MUTED, fontSize = 14.sp, textAlign = TextAlign.Center
                        )
                        VoiceButton(uiL("Close", "Закрыть"), null, false, Modifier.fillMaxWidth()) { onClose() }
                    } else if (line.status == VoiceDirector.Status.WAITING) {
                        // the button stays the same one while a take starts, so a finger that is still down keeps recording
                        val lineId by rememberUpdatedState(line.id)
                        if (recording) {
                            VoiceWave(levels, V_RED, Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp))
                            Text(
                                String.format(Locale.US, "00:%04.1f", elapsed / 1000.0), color = V_TEXT, fontSize = 22.sp, fontWeight = FontWeight.SemiBold
                            )
                        }
                        Box(
                            Modifier.size(84.dp).clip(RoundedCornerShape(42.dp)).background(V_RED).pointerInput(Unit) {
                                detectTapGestures(onPress = {
                                    if (recording && latched) {
                                        finish()
                                    } else if (!recording) {
                                        begin(lineId)
                                        if (recording) {
                                            val t0 = SystemClock.uptimeMillis()
                                            tryAwaitRelease()
                                            // a quick tap starts a take that goes on until the next tap; a long hold ends when the finger lifts
                                            if (recording && !latched) {
                                                if (SystemClock.uptimeMillis() - t0 < 350L) latched = true else finish()
                                            }
                                        }
                                    }
                                })
                            },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                if (recording) Icons.Rounded.Stop else Icons.Rounded.Mic,
                                if (recording) uiL("Stop", "Стоп") else uiL("Record", "Запись"), Modifier.size(38.dp), tint = Color.White
                            )
                        }
                        Text(
                            when {
                                recording && latched -> uiL("Tap to stop", "Нажмите, чтобы остановить")
                                recording -> uiL("Let go to stop", "Отпустите, чтобы остановить")
                                else -> uiL("Hold to record", "Удерживайте для записи")
                            },
                            color = V_MUTED, fontSize = 13.sp
                        )
                        if (recording) VoiceButton(uiL("Cancel take", "Отменить дубль"), null, false, Modifier.fillMaxWidth()) { cancelTake() }
                        else VoiceButton(uiL("Skip line", "Пропустить"), null, false, Modifier.fillMaxWidth()) { VoiceDirector.skip(line.id) }
                    } else {
                        // review
                        val draft = VoiceDirector.draft(line.id)
                        val bars = remember(line.id, line.takes) { peaksOf(draft, 64) }
                        val st = line.stats
                        VoiceWave(bars, V_TEXT.copy(alpha = 0.75f), Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp))
                        if (st != null) Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column {
                                Text(uiL("Length", "Длина"), color = V_MUTED, fontSize = 12.sp)
                                Text(String.format(Locale.US, "%.1f s", st.seconds), color = V_TEXT, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Column {
                                Text(uiL("Peak", "Пик"), color = V_MUTED, fontSize = 12.sp)
                                Text(if (st.peakDb <= -99f) "-\u221E dB" else String.format(Locale.US, "%.0f dB", st.peakDb), color = V_TEXT, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Column {
                                Text(uiL("Loudness", "Громкость"), color = V_MUTED, fontSize = 12.sp)
                                Text(levelText(st.level), color = V_TEXT, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            VoiceButton(
                                if (playing) uiL("Stop", "Стоп") else uiL("Play", "Слушать"), if (playing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, false,
                                Modifier.weight(1f), enabled = draft != null && !saving
                            ) { if (playing) stopPlayer() else if (draft != null) play(draft) }
                            VoiceButton(uiL("Retake", "Заново"), Icons.Rounded.Replay, line.retake, Modifier.weight(1f), enabled = !saving) {
                                stopPlayer()
                                VoiceDirector.retake(line.id)
                            }
                            VoiceButton(uiL("Keep", "Оставить"), Icons.Rounded.Check, !line.retake, Modifier.weight(1f), enabled = draft != null && !saving) { keep(line) }
                        }
                        Text(
                            if (saving) uiL("Saving…", "Сохраняю…") else uiL("Saves to ${line.path}", "Сохранится в ${line.path}"),
                            color = V_MUTED, fontSize = 12.sp, textAlign = TextAlign.Center
                        )
                    }
                    if (message.isNotEmpty()) Text(message, color = V_RED, fontSize = 13.sp, textAlign = TextAlign.Center)
                }
            }
        }
    }
}
