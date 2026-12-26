package com.expressive.keyboard

import android.content.Context
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.sin

/*
 * 12.2.1 beta 25: the listening bar. Voice typing with the keyboard still on screen: a row (source, live words or tone buttons) and a
 * bar with waves in the accent color. The old voice panel stays; the user picks one in the panel's Look page.
 */
enum class VoiceBarPhase { OFF, READY, LISTENING, CLEANING, DONE }

internal object VoiceBarStyle {
    private const val KEY = "voice_bar"
    fun isOn(c: Context): Boolean = KeyboardPrefs.prefs(c).getBoolean(KEY, true)
    fun set(c: Context, on: Boolean) = KeyboardPrefs.edit(c) { putBoolean(KEY, on) }
}

private fun plainWord(w: String) = w.lowercase().filter { it.isLetterOrDigit() }

/** Positions of the words of [said] that are not in [kept] (longest common subsequence). Long texts are not compared. */
internal fun voiceRemoved(said: List<String>, kept: List<String>): Set<Int> {
    if (said.size > 300 || kept.size > 300) return emptySet()
    val a = said.map(::plainWord)
    val b = kept.map(::plainWord)
    val t = Array(a.size + 1) { IntArray(b.size + 1) }
    for (i in a.indices.reversed()) for (j in b.indices.reversed()) {
        t[i][j] = if (a[i] == b[j]) t[i + 1][j + 1] + 1 else maxOf(t[i + 1][j], t[i][j + 1])
    }
    val out = HashSet<Int>()
    var i = 0
    var j = 0
    while (i < a.size) {
        if (j < b.size && a[i] == b[j]) { i++; j++ }
        else if (j >= b.size || t[i + 1][j] >= t[i][j + 1]) { out += i; i++ }
        else j++
    }
    return out
}

internal fun voiceWords(s: String): List<String> = s.split(Regex("\\s+")).filter { it.isNotEmpty() }

@Composable
internal fun VoiceBarStrip(state: KeyboardState, actions: KeyboardActions, voice: VoiceInput, settings: KeyboardSettings, palette: KeyPalette, font: FontFamily) {
    val context = LocalContext.current
    val custom = remember(settings.voiceAccent) { parseVoiceAccent(settings.voiceAccent) }
    val accent = custom ?: palette.accent
    val onAccent = if (custom == null) palette.onAccent else if (custom.luminance() > 0.5f) Color(0xFF1B1B1B) else Color.White
    val phase = state.voiceBar
    val methods by produceState(voiceMethodsCache ?: emptyList<VoiceMethod>()) {
        value = withContext(Dispatchers.IO) { voiceMethods(context) }.also { voiceMethodsCache = it }
    }
    val external = settings.voiceMethod != "auto" && !state.rambler
    val appName = methods.firstOrNull { it.id == settings.voiceMethod }?.title ?: uiL("your voice app", "ваше приложение")
    val source = if (state.rambler) "Rambler" else if (external) appName else uiL("Built-in", "Встроенный")

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (phase == VoiceBarPhase.DONE) {
                listOf(
                    "said" to uiL("As said", "Как есть"), "clean" to uiL("Clean", "Чисто"),
                    "formal" to uiL("Formal", "Деловой"), "short" to uiL("Short", "Короче")
                ).forEach { (id, label) ->
                    val on = state.voiceTone == id
                    Box(
                        Modifier.weight(1f).fillMaxHeight()
                            .voiceGlass(if (on) 20.dp else 12.dp, if (on) accent else palette.func, if (on) 0.86f else 0.4f)
                            .clickable { actions.voiceTone(id) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(label, color = if (on) onAccent else palette.onFunc, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
                    }
                }
            } else {
                Box(
                    Modifier.widthIn(max = 120.dp).fillMaxHeight().voiceGlass(20.dp, palette.func, 0.4f)
                        .clickable { actions.voiceBarPanel(true) }.padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("$source ▾", color = palette.onFunc, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val said = if (phase == VoiceBarPhase.LISTENING) (state.voiceSaid + " " + voice.partial) else state.voiceSaid
                val words = remember(said) { voiceWords(said) }
                val junk = remember(said) { voiceRemoved(words, voiceWords(LocalSpeechClean.clean(said, state.language.id.substringBefore('-')))) }
                val line = buildAnnotatedString {
                    for (i in maxOf(0, words.size - 9) until words.size) {
                        val style = if (i !in junk) SpanStyle()
                        else if (phase == VoiceBarPhase.CLEANING) SpanStyle(textDecoration = TextDecoration.LineThrough, color = palette.muted)
                        else SpanStyle(background = accent.copy(alpha = 0.3f))
                        withStyle(style) { append(words[i]) }
                        append(" ")
                    }
                }
                val hint = if (phase == VoiceBarPhase.READY) {
                    state.voiceNote.ifEmpty { if (external) uiL("Tap the mic to talk with $appName", "Нажмите микрофон: $appName") else uiL("Tap the mic and speak", "Нажмите микрофон и говорите") }
                } else voice.status
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    if (words.isEmpty()) { if (phase != VoiceBarPhase.READY) Text(hint, color = palette.muted, fontFamily = font, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) }
                    else Text(line, color = palette.onLetter, fontFamily = font, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, textAlign = TextAlign.Center)
                }
            }
        }

        // 12.2.1 beta 36: the same glass as the keys (video blur or static blur) under the light. No blur: a solid surface tinted with the accent.
        Box(Modifier.fillMaxWidth().height(56.dp).voiceGlass(28.dp, lerp(palette.func.copy(alpha = 1f), accent, 0.08f), 0.36f)) {
            val glow = !VoiceGlow.failed
            if (glow) {
                val mode = when {
                    phase == VoiceBarPhase.LISTENING -> 1f
                    phase == VoiceBarPhase.CLEANING -> 2f
                    phase == VoiceBarPhase.DONE || state.voiceNote.isNotEmpty() -> 3f
                    else -> 0f
                }
                AndroidView({ VoiceGlowView(it) }, Modifier.matchParentSize()) {
                    it.mode = mode
                    it.accent = accent
                    it.level = if (mode == 1f) voice.rms.coerceIn(0f, 10f) / 10f else 0f
                }
            }
            if (phase == VoiceBarPhase.READY && state.voiceSaid.isBlank()) {
                val ready = state.voiceNote.ifEmpty { if (external) uiL("Tap the mic to talk with $appName", "Нажмите микрофон: $appName") else uiL("Tap the mic and speak", "Нажмите микрофон и говорите") }
                Text(ready, Modifier.align(Alignment.Center).padding(horizontal = 58.dp), color = palette.onFunc, fontFamily = font, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            }
            when (phase) {
                VoiceBarPhase.LISTENING -> if (!glow) VoiceWaves(voice, accent)
                VoiceBarPhase.CLEANING -> if (!glow) VoiceSweep(accent)
                VoiceBarPhase.DONE -> {
                    val note = state.voiceNote.ifEmpty {
                        val words = voiceWords(state.voiceSaid)
                        val gone = voiceRemoved(words, voiceWords(state.voiceShown))
                        val runs = gone.count { it - 1 !in gone }
                        when {
                            state.voiceTone == "formal" || state.voiceTone == "short" -> uiL("Rewritten", "Переписано")
                            state.voiceTone == "said" -> uiL("As you said it", "Как вы сказали")
                            runs > 0 -> uiL("Fixed: $runs", "Исправлено: $runs")
                            state.voiceShown != state.voiceSaid -> uiL("Polished", "Приведено в порядок")
                            else -> uiL("Nothing to fix", "Править нечего")
                        }
                    }
                    Text(note, Modifier.align(Alignment.Center).padding(horizontal = 58.dp), color = palette.onFunc, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 2, textAlign = TextAlign.Center)
                }
                else -> {}
            }
            val undo = phase == VoiceBarPhase.DONE
            VoiceBarButton(
                Modifier.align(Alignment.CenterStart).padding(start = 6.dp),
                if (undo) Icons.AutoMirrored.Rounded.Undo else Icons.Rounded.Close,
                if (undo) uiL("Undo", "Отменить") else uiL("Cancel", "Отмена"), palette.letter.copy(alpha = 0.6f), palette.onLetter
            ) { actions.voiceBarCancel() }
            if (phase != VoiceBarPhase.CLEANING) {
                val mic = phase == VoiceBarPhase.READY
                VoiceBarButton(
                    Modifier.align(Alignment.CenterEnd).padding(end = 6.dp),
                    if (mic) Icons.Rounded.Mic else Icons.Rounded.Check,
                    if (mic) uiL("Speak", "Говорить") else uiL("Done", "Готово"), accent, onAccent
                ) { actions.voiceBarMain() }
            }
        }
    }
}

/**
 * 12.2.1 beta 36: glass for the voice bar and its chips. Over a video with frosted keys the video thread blurs behind it; with a
 * blurred picture it is drawn like a glass key (bevel refraction, also on Android 8-12); otherwise it is solid.
 * [strength] is how much of [color] lies over the blur.
 */
private fun Modifier.voiceGlass(radius: Dp, color: Color, strength: Float): Modifier = composed {
    val backdrop = LocalBackdrop.current
    val video = LocalFrostKeys.current
    val holder = remember { CoordsHolder() }
    val cache = remember { SkinKeyCache() }
    val solid = color.copy(alpha = 1f)
    val style = remember(solid, strength) {
        KeyStyle(
            material = SkinMaterial.GLASS, shape = SkinShape.ROUNDED, fill = SkinFill.Solid(solid.copy(alpha = strength)),
            glass = GlassSpec(refraction = 0.75f, dispersion = 0.1f, highlight = 0.7f, rim = 0.8f)
        )
    }
    val base = remember(solid) { KeyColors(solid, solid, solid, solid) }
    if (video) this.videoFrost(radius, solid, strength)
    else if (backdrop?.bitmap == null) this.clip(RoundedCornerShape(radius)).background(solid)
    else this.onGloballyPositioned { holder.coords = it }
        .drawBehind { drawSkinKey(style, base, 0f, radius.toPx(), radius.toPx(), cache, backdrop) { keyPosIn(holder, backdrop) } }
        .clip(RoundedCornerShape(radius))
}

@Composable
private fun VoiceBarButton(modifier: Modifier, icon: ImageVector, label: String, back: Color, tint: Color, onClick: () -> Unit) {
    Box(modifier.size(44.dp).clip(CircleShape).background(back).border(1.dp, GLASS_RIM, CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(22.dp))
    }
}

/** Three soft waves made of gradients (no blur, so it looks the same on old Android). The height follows the voice. */
@Composable
private fun VoiceWaves(voice: VoiceInput, accent: Color) {
    val phase = rememberInfiniteTransition(label = "waves").animateFloat(
        0f, (2 * PI).toFloat(), infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart), label = "wavePhase"
    )
    val level = animateFloatAsState(voice.rms.coerceIn(0f, 10f) / 10f, spring(dampingRatio = 0.75f, stiffness = 260f), label = "waveLevel")
    val path = remember { Path() }
    Canvas(Modifier.fillMaxSize()) {
        val step = 6.dp.toPx()
        for (layer in 0..2) {
            val base = size.height * (0.56f + layer * 0.12f)
            val tall = size.height * (0.08f + level.value * (0.30f - layer * 0.06f))
            val turns = 2.2f + layer * 0.7f
            val shift = if (layer == 1) -phase.value else phase.value * (layer / 2 + 1)
            path.reset()
            path.moveTo(0f, size.height)
            var x = 0f
            while (x < size.width + step) {
                path.lineTo(x, base + tall * sin(x / size.width * turns * 2f * PI.toFloat() + shift + layer))
                x += step
            }
            path.lineTo(size.width, size.height)
            path.close()
            val strength = 0.3f + layer * 0.25f
            drawPath(path, Brush.verticalGradient(listOf(accent.copy(alpha = strength * 0.35f), accent.copy(alpha = strength)), startY = base - tall, endY = size.height))
        }
    }
}

@Composable
private fun VoiceSweep(accent: Color) {
    val at = rememberInfiniteTransition(label = "sweep").animateFloat(0f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "sweepAt")
    Canvas(Modifier.fillMaxSize()) {
        val left = 62.dp.toPx()
        val width = size.width - left * 2
        val h = 8.dp.toPx()
        val y = (size.height - h) / 2
        val r = CornerRadius(h / 2, h / 2)
        drawRoundRect(accent.copy(alpha = 0.3f), Offset(left, y), Size(width, h), r)
        drawRoundRect(accent, Offset(left + width * 0.6f * at.value, y), Size(width * 0.4f, h), r)
    }
}
