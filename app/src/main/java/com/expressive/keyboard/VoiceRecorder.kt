package com.expressive.keyboard

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlin.math.abs
import kotlin.math.max

/*
 * 12.2.0 beta 65, PocketLight Voice Acting: records the user's own voice from the microphone as 16-bit mono at 44.1 kHz.
 *
 * One take at a time. [start] returns null when recording began, or the reason it did not. The take is kept in memory (at most
 * VoiceDirector.MAX_TAKE_SECONDS, 1.7 MB) and [stop] hands it back as a Sound; [cancel] throws it away. The caller must hold the RECORD_AUDIO permission.
 * Plugins that listen to the microphone with kb.audio use their own AudioRecord and are not touched.
 */
internal class VoiceRecorder {
    private companion object {
        const val RATE = SoundLab.RATE
        const val CHUNK = RATE / 20
    }

    private val pcm = ShortArray(RATE * VoiceDirector.MAX_TAKE_SECONDS)
    @Volatile private var count = 0
    @Volatile private var running = false
    private var thread: Thread? = null

    val recording: Boolean get() = running

    /** Milliseconds recorded so far. */
    fun elapsedMs(): Long = count * 1000L / RATE

    /**
     * [onLevel] is called about 20 times a second with the loudest sample of the last 50 ms (0 to 1), on the recorder's thread.
     * [onFull] is called once, on the same thread, when the take reached its longest length and recording stopped by itself.
     */
    @Suppress("MissingPermission")
    fun start(onLevel: (Float) -> Unit, onFull: () -> Unit): String? {
        if (running) return null
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) return "This phone cannot record at 44.1 kHz."
        val rec = try {
            AudioRecord(MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, max(min, CHUNK * 8))
        } catch (e: Exception) {
            return "The microphone could not be opened: ${e.message ?: e.javaClass.simpleName}"
        }
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            return "The microphone is busy. Close voice typing or a plugin that listens to the microphone, then try again."
        }
        try {
            rec.startRecording()
        } catch (e: Exception) {
            rec.release()
            return "The microphone could not start: ${e.message ?: e.javaClass.simpleName}"
        }
        if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            rec.release()
            return "The microphone is busy. Close voice typing or a plugin that listens to the microphone, then try again."
        }
        count = 0
        running = true
        val t = Thread({ loop(rec, onLevel, onFull) }, "voice-acting")
        t.isDaemon = true
        thread = t
        t.start()
        return null
    }

    private fun loop(rec: AudioRecord, onLevel: (Float) -> Unit, onFull: () -> Unit) {
        val buf = ShortArray(CHUNK)
        var full = false
        try {
            while (running) {
                val room = pcm.size - count
                if (room <= 0) { full = true; break }
                val n = rec.read(buf, 0, minOf(CHUNK, room))
                if (n < 0) break
                if (n == 0) continue
                System.arraycopy(buf, 0, pcm, count, n)
                var peak = 0
                for (i in 0 until n) peak = max(peak, abs(buf[i].toInt()))
                count += n
                onLevel(peak / 32768f)
                if (count >= pcm.size) { full = true; break }
            }
        } finally {
            runCatching { rec.stop() }
            rec.release()
        }
        if (full && running) {
            running = false
            onFull()
        }
    }

    /** Ends the take and returns it, or null when nothing was recorded. */
    fun stop(): Sound? {
        running = false
        runCatching { thread?.join(800) }
        thread = null
        val n = count
        if (n <= 0) return null
        return Sound(FloatArray(n) { pcm[it] / 32768f }, RATE)
    }

    fun cancel() {
        running = false
        runCatching { thread?.join(800) }
        thread = null
        count = 0
    }
}
