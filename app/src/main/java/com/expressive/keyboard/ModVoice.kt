package com.expressive.keyboard

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.media.audiofx.EnvironmentalReverb
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

// ============================================================================
// Звук мода: kb.playAudio / kb.setAudio.
// Панорама, высота тона, скорость, громкость от расстояния, реверберация и бесшовный цикл (gapless).
// Математика вынесена в VoiceMath, чтобы её можно было проверять тестами без Android.
// ============================================================================

internal object VoiceMath {
    /** Левый и правый канал для панорамы −1..1. Равная мощность, в центре оба канала 1.0 (звук без панорамы не стихает). */
    fun panGains(pan: Float): Pair<Float, Float> {
        val p = pan.coerceIn(-1f, 1f)
        val angle = (p + 1f) * (PI.toFloat() / 4f)
        val s = sqrt(2f)
        return minOf(1f, s * cos(angle)) to minOf(1f, s * sin(angle))
    }

    /**
     * Громкость от расстояния до источника. До refDistance — полная, на maxDistance — тишина, между ними
     * обратная зависимость, плавно приведённая к нулю (rolloff 1 — как в OpenAL).
     */
    fun distanceGain(distance: Float, maxDistance: Float, refDistance: Float = 1f, rolloff: Float = 1f): Float {
        if (maxDistance <= refDistance) return 1f
        val d = distance.coerceIn(refDistance, maxDistance)
        val inverse = refDistance / (refDistance + rolloff * (d - refDistance))
        val atMax = refDistance / (refDistance + rolloff * (maxDistance - refDistance))
        // вычитаем уровень на maxDistance: на краю — настоящая тишина, а не 5 %
        return ((inverse - atMax) / (1f - atMax)).coerceIn(0f, 1f)
    }
}

/** Одна реверберация на мод: все его голоса отправляют в неё часть сигнала (aux send). */
internal class ModReverb {
    private var fx: EnvironmentalReverb? = null
    var size = -1f
        private set

    /** id эффекта для attachAuxEffect или null, если устройство не умеет. size 0..1: от комнаты до большого зала. */
    fun ensure(sizeWanted: Float): Int? {
        val want = sizeWanted.coerceIn(0f, 1f)
        val cur = fx
        if (cur != null && kotlin.math.abs(want - size) < 0.01f) return cur.id
        val r = cur ?: runCatching { EnvironmentalReverb(0, 0) }.getOrNull() ?: return null
        runCatching {
            r.decayTime = (400 + 5600 * want).toInt()
            r.decayHFRatio = 800.toShort()
            r.roomLevel = (-1000).toShort()
            r.roomHFLevel = (-400).toShort()
            r.reflectionsLevel = (-800).toShort()
            r.reflectionsDelay = 20
            r.reverbLevel = (-300 + 300 * want).toInt().toShort()
            r.reverbDelay = (30 + 50 * want).toInt()
            r.diffusion = 1000.toShort()
            r.density = 1000.toShort()
            r.setEnabled(true)
        }
        fx = r
        size = want
        return r.id
    }

    fun release() {
        runCatching { fx?.release() }
        fx = null
        size = -1f
    }
}

/**
 * Один звук мода. Бесшовный цикл — две MediaPlayer цепочкой через setNextMediaPlayer: следующий уже подготовлен и
 * стартует в тот же момент, когда кончился текущий. Обычный isLooping даёт паузу на стыке.
 */
internal class ModVoice(
    private val path: String,
    private val loop: Boolean,
    private val gapless: Boolean,
    private val reverb: ModReverb,
    private val onFinished: () -> Unit
) {
    var volume = 1f
    var pan = 0f
    var pitch = 1f
    var rate = 1f
    var distance = 0f
    var maxDistance = 20f
    /** 12.1.0 beta 75: full volume up to refDistance, then the volume falls by rolloff (1 = like OpenAL). */
    var refDistance = 1f
    var rolloff = 1f
    /** 12.1.0 beta 75, positional audio: where the sound is (x, y, z) or null for a sound without a place, how strong the doppler pitch is (0 = off), and the follow-up of it. */
    var pos: FloatArray? = null
    var doppler = 0f
    val dopplerTracker = SpatialAudio.Doppler()
    /** The pitch factor the doppler effect puts on [pitch] right now. */
    var dopplerFactor = 1f
    /** 0..1: сколько сигнала уходит в реверберацию. */
    var reverbSend = 0f
    var reverbSize = 0.5f

    @Volatile private var dead = false
    private var current: MediaPlayer? = null
    private var queued: MediaPlayer? = null

    /**
     * 12.1.0 beta 2: this voice lives on one shared audio thread: its players are made, started, changed and released there, so the
     * calls to the system's media service (13 ms per playAudio and up to 23 ms per setAudio in a beta 1 report) never run on the main
     * thread. The callbacks of a player arrive on the thread that made it, so all the state below is touched by that one thread.
     * Off (BetaPrefs.voiceThread) = on the main thread, as in beta 1.
     */
    private val onThread = BetaPrefs.voiceThread
    @Volatile private var updateQueued = false
    private val applied = FloatArray(11)
    private var appliedFor: MediaPlayer? = null
    private var ratedFor: MediaPlayer? = null
    private var ratedPitch = 1f
    private var ratedRate = 1f

    private val chained get() = loop && gapless

    private fun post(block: () -> Unit) {
        if (onThread) handler.post { runCatching { block() } } else block()
    }

    private fun finished() {
        if (onThread) mainHandler.post(onFinished) else onFinished()
    }

    fun start() = post { startNow() }

    private fun startNow() {
        if (dead) return
        val first = try {
            create()
        } catch (e: Exception) {
            // the file could not be opened: the voice is over, the script is told it finished
            dead = true
            finished()
            return
        }
        current = first
        first.setOnPreparedListener { p ->
            if (dead) return@setOnPreparedListener
            apply(p, withRate = true)
            p.start()
            if (chained) queueNext(p)
        }
        first.prepareAsync()
    }

    private fun create(): MediaPlayer {
        val mp = MediaPlayer()
        mp.setAudioAttributes(
            // a player build is a game: media volume, not the system sounds
            AudioAttributes.Builder().setUsage(if (BuildConfig.PLAYER) AudioAttributes.USAGE_GAME else AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(if (BuildConfig.PLAYER) AudioAttributes.CONTENT_TYPE_MUSIC else AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        )
        mp.setDataSource(path)
        mp.isLooping = loop && !gapless
        mp.setOnCompletionListener { done ->
            if (dead) return@setOnCompletionListener
            if (chained) {
                // следующий уже играет сам: делаем его текущим и готовим ещё один
                val next = queued
                queued = null
                runCatching { done.release() }
                if (next != null) {
                    current = next
                    apply(next, withRate = true)
                    queueNext(next)
                } else {
                    // следующий не успел подготовиться (очень короткий файл): начинаем заново, пауза неизбежна
                    current = null
                    startNow()
                }
            } else if (!loop) {
                runCatching { done.release() }
                if (current === done) current = null
                dead = true
                finished()
            }
        }
        return mp
    }

    private fun queueNext(after: MediaPlayer) {
        if (dead) return
        val n = try {
            create()
        } catch (e: Exception) {
            return
        }
        n.setOnPreparedListener { p ->
            if (dead || current !== after) {
                runCatching { p.release() }
                return@setOnPreparedListener
            }
            apply(p, withRate = false)
            queued = p
            runCatching { after.setNextMediaPlayer(p) }
        }
        n.prepareAsync()
    }

    /**
     * Применяет громкость, панораму, реверберацию, а при withRate — ещё высоту тона и скорость.
     * Высоту тона нельзя задавать у игрока, который ждёт в очереди: на некоторых версиях Android PlaybackParams запускает воспроизведение.
     * 12.1.0 beta 2: the pitch and speed are set again only when they changed (each set is a call to the media service).
     */
    private fun apply(mp: MediaPlayer, withRate: Boolean) {
        val (l, r) = VoiceMath.panGains(pan)
        val g = (volume * VoiceMath.distanceGain(distance, maxDistance, refDistance, rolloff)).coerceIn(0f, 1f)
        runCatching { mp.setVolume(l * g, r * g) }
        runCatching {
            if (reverbSend > 0f) {
                reverb.ensure(reverbSize)?.let { id ->
                    mp.attachAuxEffect(id)
                    mp.setAuxEffectSendLevel(reverbSend.coerceIn(0f, 1f))
                }
            } else {
                mp.setAuxEffectSendLevel(0f)
            }
        }
        if (withRate) {
            val shown = (pitch * dopplerFactor).coerceIn(0.25f, 4f)
            val wanted = shown != 1f || rate != 1f
            val had = ratedFor === mp && (ratedPitch != 1f || ratedRate != 1f)
            if ((wanted || had) && (ratedFor !== mp || shown != ratedPitch || rate != ratedRate)) {
                runCatching { mp.playbackParams = PlaybackParams().setPitch(shown).setSpeed(rate.coerceIn(0.25f, 4f)) }
                ratedFor = mp
                ratedPitch = shown
                ratedRate = rate
            }
            appliedFor = mp
            rememberApplied()
        }
    }

    private fun rememberApplied() {
        applied[0] = volume; applied[1] = pan; applied[2] = pitch; applied[3] = rate
        applied[4] = distance; applied[5] = maxDistance; applied[6] = reverbSend; applied[7] = reverbSize
        applied[8] = refDistance; applied[9] = rolloff; applied[10] = dopplerFactor
    }

    private fun sameAsApplied() =
        applied[0] == volume && applied[1] == pan && applied[2] == pitch && applied[3] == rate &&
            applied[4] == distance && applied[5] == maxDistance && applied[6] == reverbSend && applied[7] == reverbSize &&
            applied[8] == refDistance && applied[9] == rolloff && applied[10] == dopplerFactor

    /**
     * 12.1.0 beta 75: works out pan, distance and the doppler pitch from the listener and [pos]. Called by the script host when the listener
     * moves, when the sound is played and when its `pos` is set. Returns false for a sound without a place.
     */
    fun place(listener: SpatialAudio.Listener, nowMs: Long): Boolean {
        val p = pos ?: return false
        val r = SpatialAudio.place(listener, p[0], p[1], p[2], if (doppler > 0f) dopplerTracker else null, doppler, nowMs)
        pan = r.pan
        distance = r.distance
        dopplerFactor = r.pitchFactor
        return true
    }

    /** kb.setAudio: меняет параметры уже играющего звука. */
    fun update() {
        if (dead) return
        if (!onThread) {
            updateNow()
            return
        }
        // a burst of setAudio calls becomes one change with the newest values
        if (updateQueued) return
        updateQueued = true
        handler.post {
            updateQueued = false
            runCatching { updateNow() }
        }
    }

    private fun updateNow() {
        if (dead) return
        val cur = current
        if (cur != null && cur === appliedFor && sameAsApplied()) return
        cur?.let { apply(it, withRate = true) }
        // игрок в очереди получит высоту тона, когда станет текущим
        queued?.let { apply(it, withRate = false) }
    }

    fun stop() {
        dead = true
        if (onThread) {
            handler.post { runCatching { releaseAll(takePlayers()) } }
            return
        }
        val players = takePlayers()
        // 12.1.0 alpha 32: stop and release ask the system's media service; a report showed the main thread waiting 107 ms in release
        if (BetaPrefs.audioOffMain) {
            Thread({ releaseAll(players) }, "voice-release").also { it.isDaemon = true }.start()
        } else releaseAll(players)
    }

    private fun takePlayers(): List<MediaPlayer?> {
        val players = listOf(current, queued)
        current = null
        queued = null
        return players
    }

    private fun releaseAll(players: List<MediaPlayer?>) {
        for (p in players) {
            if (p != null) {
                runCatching { p.setOnCompletionListener(null) }
                runCatching { p.stop() }
                runCatching { p.release() }
            }
        }
    }

    private companion object {
        private val handler: Handler by lazy {
            val t = HandlerThread("voice-audio")
            t.isDaemon = true
            t.start()
            Handler(t.looper)
        }
        private val mainHandler = Handler(Looper.getMainLooper())
    }
}
