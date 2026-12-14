package com.expressive.keyboard

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
import kotlin.math.*

/* 12.2.0 beta 22, PocketLight Sound Lab: the synth, the edits and WAV. No Android classes, so MCP and the Studio share it. */

class Sound(val data: FloatArray, val rate: Int) {
    val seconds: Float get() = data.size.toFloat() / rate
}

data class SfxParams(
    val type: String = "jump", val length: Float = 0.4f, val pitch: Float = 0.5f, val punch: Float = 0.4f,
    val noise: Float = 0f, val decay: Float = 0.4f, val volume: Float = 0.8f, val seed: Int = 1
) {
    fun toMap(): Map<String, Any?> = linkedMapOf("type" to type, "length" to length.toDouble(), "pitch" to pitch.toDouble(),
        "punch" to punch.toDouble(), "noise" to noise.toDouble(), "decay" to decay.toDouble(), "volume" to volume.toDouble(), "seed" to seed)
}

object SoundLab {
    const val RATE = 44100
    const val MAX_SFX_SECONDS = 10f
    const val MAX_IMPORT_SECONDS = 40f
    val TYPES = listOf("jump", "laser", "hit", "explosion", "coin", "click")
    val EDITS = listOf("trim", "fade_in", "fade_out", "reverse", "echo", "normalize", "volume", "speed")

    fun preset(type: String): SfxParams = when (type) {
        "laser" -> SfxParams(type, 0.35f, 0.55f, 0.3f, 0f, 0.3f)
        "hit" -> SfxParams(type, 0.25f, 0.4f, 0.7f, 0.45f, 0.6f)
        "explosion" -> SfxParams(type, 1.2f, 0.25f, 0.7f, 0.65f, 0.35f)
        "coin" -> SfxParams(type, 0.35f, 0.55f, 0.2f, 0f, 0.3f)
        "click" -> SfxParams(type, 0.06f, 0.5f, 0.3f, 0f, 0.7f)
        else -> SfxParams("jump")
    }

    fun random(type: String): SfxParams {
        val r = Random()
        val p = preset(type)
        fun near(v: Float) = (v + (r.nextFloat() - 0.5f) * 0.4f).coerceIn(0f, 1f)
        return p.copy(length = (p.length * (0.7f + r.nextFloat() * 0.6f)), pitch = near(p.pitch), punch = near(p.punch),
            noise = if (p.noise > 0f) near(p.noise) else 0f, decay = near(p.decay), seed = r.nextInt(100000))
    }

    fun render(p: SfxParams): Sound {
        val len = p.length.coerceIn(0.02f, MAX_SFX_SECONDS)
        val n = (len * RATE).toInt()
        val out = FloatArray(n)
        val r = Random(p.seed.toLong())
        var phase = 0.0
        var low1 = 0f
        var low2 = 0f
        for (i in 0 until n) {
            val t = i.toFloat() / n
            val f = when (p.type) {
                "laser" -> 400f * 2f.pow(p.pitch * 2.5f) * (1f - 0.85f * t)
                "coin" -> 700f * 2f.pow(p.pitch) * (if (t > 0.25f) 1.5f else 1f)
                "click" -> 1000f * 2f.pow(p.pitch * 2f)
                "hit" -> 100f * 2f.pow(p.pitch * 2f) * (1f - 0.6f * t)
                "explosion" -> (40f + 80f * p.pitch) * (1f - 0.5f * t)
                else -> 200f * 2f.pow(p.pitch * 2f) * (1f + 1.5f * t)
            }
            phase += f.toDouble() / RATE
            val x = (phase - floor(phase)).toFloat()
            val tone = when (p.type) {
                "jump", "laser" -> if (x < 0.5f) 0.5f else -0.5f
                "hit" -> 4f * abs(x - 0.5f) - 1f
                else -> sin(2.0 * PI * x).toFloat()
            }
            // Noise always goes through a falling low-pass filter: raw white noise is the "TV with no signal" sound.
            val cut = (300f + p.pitch * 3000f) * (1f - 0.9f * t) + 60f
            val a = (2f * PI.toFloat() * cut) / (2f * PI.toFloat() * cut + RATE)
            low1 += a * (r.nextFloat() * 2f - 1f - low1)
            low2 += a * (low1 - low2)
            val rumble = (low2 * 4f).coerceIn(-1f, 1f)
            val attack = min(1f, i / (RATE * 0.004f))
            val release = min(1f, (n - i) / (RATE * 0.008f))
            val env = attack * release * (1f - t).pow(1f + p.decay * 4f) * (1f + p.punch * max(0f, 1f - t * 8f))
            val noise = p.noise.coerceIn(0f, 1f)
            out[i] = (tone * (1f - noise) + rumble * noise) * env
        }
        return scaled(Sound(out, RATE), p.volume.coerceIn(0f, 1f) * 0.95f)
    }

    private fun peak(s: Sound): Float { var m = 0f; for (v in s.data) m = max(m, abs(v)); return m }

    private fun scaled(s: Sound, to: Float): Sound {
        val m = peak(s)
        return if (m <= 0f) s else Sound(FloatArray(s.data.size) { s.data[it] * to / m }, s.rate)
    }

    /** trim uses start and end (0..1 of the sound); volume and speed use amount (1 = unchanged). */
    fun edit(s: Sound, op: String, amount: Float = 1f, start: Float = 0f, end: Float = 1f): Sound {
        val d = s.data
        val n = d.size
        require(n > 0) { "The sound is empty" }
        return when (op) {
            "trim" -> {
                val a = (start.coerceIn(0f, 1f) * n).toInt()
                val b = (end.coerceIn(0f, 1f) * n).toInt()
                require(b > a) { "end must be after start" }
                Sound(d.copyOfRange(a, b), s.rate)
            }
            "fade_in" -> { val k = max(1, n / 5); Sound(FloatArray(n) { d[it] * min(1f, it.toFloat() / k) }, s.rate) }
            "fade_out" -> { val k = max(1, n / 5); Sound(FloatArray(n) { d[it] * min(1f, (n - 1 - it).toFloat() / k) }, s.rate) }
            "reverse" -> Sound(FloatArray(n) { d[n - 1 - it] }, s.rate)
            "echo" -> {
                val gap = (s.rate * 0.18f).toInt()
                val total = min(n + gap * 3, (s.rate * MAX_IMPORT_SECONDS).toInt())
                val out = d.copyOf(max(n, total))
                for (i in gap until out.size) out[i] += out[i - gap] * 0.4f
                Sound(FloatArray(out.size) { out[it].coerceIn(-1f, 1f) }, s.rate)
            }
            "normalize" -> scaled(s, 0.95f)
            "volume" -> Sound(FloatArray(n) { (d[it] * amount.coerceIn(0f, 4f)).coerceIn(-1f, 1f) }, s.rate)
            "speed" -> {
                val k = amount.coerceIn(0.25f, 4f)
                val m = min(max(1, (n / k).toInt()), (s.rate * MAX_IMPORT_SECONDS).toInt())
                Sound(FloatArray(m) { at(d, it * k.toDouble()) }, s.rate)
            }
            else -> throw IllegalArgumentException("Unknown edit \"$op\"")
        }
    }

    private fun at(d: FloatArray, x: Double): Float {
        val i = x.toInt().coerceIn(0, d.size - 1)
        val j = min(i + 1, d.size - 1)
        return d[i] + (d[j] - d[i]) * (x - i).toFloat().coerceIn(0f, 1f)
    }

    /** At most 44.1 kHz and MAX_IMPORT_SECONDS, so the WAV fits the project's file limit. */
    fun fit(s: Sound): Sound {
        val rate = min(s.rate, RATE)
        val count = min(s.data.size.toLong() * rate / s.rate, (rate * MAX_IMPORT_SECONDS).toLong()).toInt()
        if (rate == s.rate && count == s.data.size) return s
        val step = s.rate.toDouble() / rate
        return Sound(FloatArray(count) { at(s.data, it * step) }, rate)
    }

    fun wav(s: Sound): ByteArray {
        val size = s.data.size * 2
        val b = ByteBuffer.allocate(44 + size).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + size).put("WAVEfmt ".toByteArray()).putInt(16)
        b.putShort(1).putShort(1).putInt(s.rate).putInt(s.rate * 2).putShort(2).putShort(16)
        b.put("data".toByteArray()).putInt(size)
        for (v in s.data) b.putShort((v.coerceIn(-1f, 1f) * 32767f).toInt().toShort())
        return b.array()
    }

    fun fromPcm16(bytes: ByteArray, rate: Int, channels: Int): Sound {
        val c = max(1, channels)
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val out = FloatArray(bytes.size / (2 * c)) { i ->
            var sum = 0f
            for (k in 0 until c) sum += b.getShort((i * c + k) * 2) / 32768f
            sum / c
        }
        return Sound(out, rate)
    }

    /** 16-bit PCM WAV; null for anything else (the Studio then asks the phone's decoder). */
    fun readWav(bytes: ByteArray): Sound? {
        if (bytes.size < 44 || String(bytes, 0, 4) != "RIFF" || String(bytes, 8, 4) != "WAVE") return null
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var at = 12
        var rate = 0
        var channels = 0
        var bits = 0
        var format = 0
        while (at + 8 <= bytes.size) {
            val id = String(bytes, at, 4)
            val size = b.getInt(at + 4)
            if (size < 0) return null
            if (id == "fmt " && at + 24 <= bytes.size) {
                format = b.getShort(at + 8).toInt(); channels = b.getShort(at + 10).toInt()
                rate = b.getInt(at + 12); bits = b.getShort(at + 22).toInt()
            }
            if (id == "data") {
                if (format != 1 || bits != 16 || rate <= 0 || channels <= 0) return null
                val end = min(bytes.size.toLong(), at + 8L + size).toInt()
                return fromPcm16(bytes.copyOfRange(at + 8, end), rate, channels)
            }
            if (at + 8L + size > bytes.size) return null
            at += 8 + size + (size and 1)
        }
        return null
    }

    /** What an AI that cannot hear gets instead. */
    fun report(s: Sound): String {
        val n = s.data.size
        if (n == 0) return "empty sound"
        var sum = 0.0
        var clipped = 0
        var crossings = 0
        for (i in 0 until n) {
            val v = s.data[i]
            sum += v.toDouble() * v
            if (abs(v) >= 0.999f) clipped++
            if (i > 0 && (v >= 0f) != (s.data[i - 1] >= 0f)) crossings++
        }
        val levels = " .:-=+*#"
        val wave = (0 until 32).map { c ->
            var m = 0f
            for (i in (c.toLong() * n / 32).toInt() until ((c + 1L) * n / 32).toInt()) m = max(m, abs(s.data[i]))
            levels[(m * (levels.length - 1)).toInt().coerceIn(0, levels.length - 1)]
        }.joinToString("")
        val noisy = crossings.toFloat() / n > 0.3f
        return String.format(java.util.Locale.US, "length %.2f s, %d Hz mono, peak %.2f, rms %.2f, clipped samples %d\nloudness over time: [%s]",
            s.seconds, s.rate, peak(s), sqrt(sum / n), clipped, wave) +
            (if (noisy) "\nWarning: this sounds like plain noise. Lower noise or pitch." else "")
    }
}
