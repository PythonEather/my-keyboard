package com.expressive.keyboard

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
import kotlin.math.*

/* 12.2.0 beta 22, PocketLight Sound Lab: the synth, the edits and WAV. No Android classes, so MCP and the Studio share it.
 * 12.2.0 beta 23: type "custom", a sound made from a wave the user draws or an AI sends.
 * 12.2.0 beta 27: a safer synth (capped noise, powerup and whoosh, smoother AI waves, a better noise check) and mix for remix_sound. */

class Sound(val data: FloatArray, val rate: Int) {
    val seconds: Float get() = data.size.toFloat() / rate
}

data class SfxParams(
    val type: String = "jump", val length: Float = 0.4f, val pitch: Float = 0.5f, val punch: Float = 0.4f,
    val noise: Float = 0f, val decay: Float = 0.4f, val volume: Float = 0.8f, val seed: Int = 1,
    /** Type "custom" only: how far the pitch slides over the sound, -1 (two octaves down) to 1 (two octaves up). */
    val sweep: Float = 0f,
    /** Type "custom" only: one cycle of the wave, 4 to 512 points from -1 to 1; null is a sine. */
    val wave: List<Float>? = null
) {
    fun toMap(): Map<String, Any?> {
        val m = linkedMapOf<String, Any?>("type" to type, "length" to length.toDouble(), "pitch" to pitch.toDouble(),
            "punch" to punch.toDouble(), "noise" to noise.toDouble(), "decay" to decay.toDouble(), "volume" to volume.toDouble(), "seed" to seed)
        if (type == "custom") {
            m["sweep"] = sweep.toDouble()
            m["wave"] = (wave ?: SoundLab.shape("sine")).map { Math.round(it * 1000f) / 1000.0 }
        }
        return m
    }

    companion object {
        /** A recipe read back from its .sfx.json; keys that an older recipe does not have get their default. */
        fun fromMap(m: Map<*, *>): SfxParams {
            fun n(k: String, d: Float) = (m[k] as? Number)?.toFloat() ?: d
            val type = m["type"] as? String ?: throw IllegalArgumentException("The recipe has no type")
            require(type in SoundLab.KINDS) { "Unknown type \"$type\"" }
            val wave = (m["wave"] as? List<*>)?.map { (it as? Number)?.toFloat() ?: throw IllegalArgumentException("The wave has a value that is not a number") }
            return SfxParams(type, n("length", 0.4f), n("pitch", 0.5f), n("punch", 0.4f), n("noise", 0f), n("decay", 0.4f), n("volume", 0.8f),
                (m["seed"] as? Number)?.toInt() ?: 1, n("sweep", 0f), wave?.let { SoundLab.cleanWave(it) })
        }
    }
}

object SoundLab {
    const val RATE = 44100
    const val MAX_SFX_SECONDS = 10f
    const val MAX_IMPORT_SECONDS = 40f
    const val MAX_WAVE = 512
    const val MAX_HARMONICS = 16
    /** 12.2.0 beta 27: the most noise a sound may mix in (a whoosh may use more) and the highest cutoff of that noise. Pure noise is the "TV with no signal" sound. */
    const val NOISE_MAX = 0.7f
    const val WHOOSH_NOISE_MAX = 0.9f
    const val NOISE_CUTOFF_MAX = 2400f
    /** A wave sent by an AI that crosses zero more often than this in one cycle is static, not a tone. */
    const val MAX_WAVE_CROSSINGS = 40
    val TYPES = listOf("jump", "laser", "hit", "explosion", "coin", "click", "powerup", "whoosh")
    /** The presets and the one that plays a wave of your own. */
    val KINDS = TYPES + "custom"
    val SHAPES = listOf("sine", "square", "saw", "triangle", "pulse")
    val EDITS = listOf("trim", "fade_in", "fade_out", "reverse", "echo", "normalize", "volume", "speed")

    fun preset(type: String): SfxParams = when (type) {
        "laser" -> SfxParams(type, 0.35f, 0.55f, 0.3f, 0f, 0.3f)
        "hit" -> SfxParams(type, 0.25f, 0.4f, 0.7f, 0.45f, 0.6f)
        "explosion" -> SfxParams(type, 1.2f, 0.25f, 0.7f, 0.65f, 0.35f)
        "coin" -> SfxParams(type, 0.35f, 0.55f, 0.2f, 0f, 0.3f)
        "click" -> SfxParams(type, 0.06f, 0.5f, 0.3f, 0f, 0.7f)
        "powerup" -> SfxParams(type, 0.5f, 0.5f, 0.2f, 0f, 0.3f)
        "whoosh" -> SfxParams(type, 0.6f, 0.45f, 0f, 0.85f, 0.3f)
        "custom" -> SfxParams(type, 0.5f, 0.45f, 0.2f, 0f, 0.35f)
        else -> SfxParams("jump")
    }

    fun random(type: String): SfxParams {
        val r = Random()
        val p = preset(type)
        fun near(v: Float) = (v + (r.nextFloat() - 0.5f) * 0.4f).coerceIn(0f, 1f)
        return p.copy(length = (p.length * (0.7f + r.nextFloat() * 0.6f)), pitch = near(p.pitch), punch = near(p.punch),
            noise = if (p.noise > 0f) near(p.noise) else 0f, decay = near(p.decay), seed = r.nextInt(100000))
    }

    /** One cycle of a basic wave, n points. */
    fun shape(name: String, n: Int = 64): List<Float> = when (name) {
        "sine" -> List(n) { sin(2.0 * PI * it / n).toFloat() }
        "square" -> List(n) { if (it < n / 2) 1f else -1f }
        "saw" -> List(n) { 2f * it / n - 1f }
        "triangle" -> List(n) { val x = it.toFloat() / n; if (x < 0.5f) 4f * x - 1f else 3f - 4f * x }
        "pulse" -> List(n) { if (it < n / 4) 1f else -1f }
        else -> throw IllegalArgumentException("Unknown shape \"$name\"")
    }

    /** A wave built from sine harmonics: amounts[0] is the pitch itself, amounts[1] twice that, and so on. */
    fun harmonics(amounts: List<Float>, n: Int = 128): List<Float> {
        require(amounts.size in 1..MAX_HARMONICS) { "Send 1 to $MAX_HARMONICS harmonics, not ${amounts.size}" }
        require(amounts.all { it.isFinite() }) { "A harmonic is not a number" }
        return cleanWave(List(n) { i ->
            var sum = 0.0
            for ((h, a) in amounts.withIndex()) sum += a.coerceIn(-1f, 1f) * sin(2.0 * PI * (h + 1) * i / n)
            sum.toFloat()
        })
    }

    /** A bright-ish wave that is different each time. */
    fun randomWave(r: Random = Random()): List<Float> =
        harmonics(List(2 + r.nextInt(6)) { (if (it == 0) 0.5f + r.nextFloat() * 0.5f else r.nextFloat()) / (it + 1) })

    /** Checks a drawn or sent wave: 4 to MAX_WAVE numbers, kept inside -1..1, centred (no offset, so no thump) and scaled so its peak is 1. */
    fun cleanWave(points: List<Float>): List<Float> {
        require(points.size in 4..MAX_WAVE) { "A wave needs 4 to $MAX_WAVE points, not ${points.size}" }
        require(points.all { it.isFinite() }) { "The wave has a value that is not a number" }
        val c = points.map { it.coerceIn(-1f, 1f) }
        val mean = c.sum() / c.size
        val centred = c.map { it - mean }
        val peak = centred.maxOf { abs(it) }
        require(peak > 0.01f) { "The wave is flat, so it would be silent" }
        return centred.map { it / peak }
    }

    /** 12.2.0 beta 27: rounds off the sharp corners of a wave (a wrap-around average of three neighbours, twice). */
    fun smoothWave(points: List<Float>, passes: Int = 2): List<Float> {
        require(points.size in 4..MAX_WAVE) { "A wave needs 4 to $MAX_WAVE points, not ${points.size}" }
        require(points.all { it.isFinite() }) { "The wave has a value that is not a number" }
        var w = points.map { it.coerceIn(-1f, 1f) }
        repeat(passes) {
            val prev = w
            val n = prev.size
            w = List(n) { i -> 0.25f * prev[(i + n - 1) % n] + 0.5f * prev[i] + 0.25f * prev[(i + 1) % n] }
        }
        return w
    }

    /** How many times one cycle of a wave crosses zero (the wrap-around counts). */
    fun waveCrossings(wave: List<Float>): Int {
        var c = 0
        for (i in wave.indices) if ((wave[i] >= 0f) != (wave[(i + 1) % wave.size] >= 0f)) c++
        return c
    }

    /** 12.2.0 beta 27: a wave an AI sends: smoothed, centred and scaled, and refused when it wiggles so much that it is static. */
    fun safeWave(points: List<Float>): List<Float> {
        val w = cleanWave(smoothWave(points))
        val c = waveCrossings(w)
        require(c <= MAX_WAVE_CROSSINGS) { "The wave crosses zero $c times in one cycle, which sounds like static" }
        return w
    }

    private fun cycle(t: FloatArray, x: Float): Float {
        val pos = x * t.size
        val i = pos.toInt().coerceIn(0, t.size - 1)
        val j = if (i + 1 >= t.size) 0 else i + 1
        return t[i] + (t[j] - t[i]) * (pos - i)
    }

    fun render(p: SfxParams): Sound {
        val len = p.length.coerceIn(0.02f, MAX_SFX_SECONDS)
        val n = (len * RATE).toInt()
        val out = FloatArray(n)
        val r = Random(p.seed.toLong())
        var phase = 0.0
        var low1 = 0f
        var low2 = 0f
        // a wave that cannot be used (flat) plays as a sine instead of failing
        val table = if (p.type == "custom") (p.wave?.let { runCatching { cleanWave(it) }.getOrNull() } ?: shape("sine")).toFloatArray() else null
        for (i in 0 until n) {
            val t = i.toFloat() / n
            val f = when (p.type) {
                "laser" -> 400f * 2f.pow(p.pitch * 2.5f) * (1f - 0.85f * t)
                "coin" -> 700f * 2f.pow(p.pitch) * (if (t > 0.25f) 1.5f else 1f)
                "click" -> 1000f * 2f.pow(p.pitch * 2f)
                "custom" -> 60f * 2f.pow(p.pitch * 5f) * 2f.pow(p.sweep.coerceIn(-1f, 1f) * 2f * t)
                "hit" -> 100f * 2f.pow(p.pitch * 2f) * (1f - 0.6f * t)
                "powerup" -> 300f * 2f.pow(p.pitch * 2f) * 2f.pow(floor(t * 4f) / 4f)
                "whoosh" -> 120f * 2f.pow(p.pitch)
                "explosion" -> (40f + 80f * p.pitch) * (1f - 0.5f * t)
                else -> 200f * 2f.pow(p.pitch * 2f) * (1f + 1.5f * t)
            }
            phase += f.toDouble() / RATE
            val x = (phase - floor(phase)).toFloat()
            val tone = when (p.type) {
                "jump", "laser", "powerup" -> if (x < 0.5f) 0.5f else -0.5f
                "hit" -> 4f * abs(x - 0.5f) - 1f
                "custom" -> cycle(table!!, x)
                else -> sin(2.0 * PI * x).toFloat()
            }
            // Noise always goes through a falling low-pass filter: raw white noise is the "TV with no signal" sound.
            val cut = if (p.type == "whoosh") (250f + p.pitch * 1500f) * sin(PI.toFloat() * t) + 120f
                else min((300f + p.pitch * 3000f) * (1f - 0.9f * t) + 60f, NOISE_CUTOFF_MAX)
            val a = (2f * PI.toFloat() * cut) / (2f * PI.toFloat() * cut + RATE)
            low1 += a * (r.nextFloat() * 2f - 1f - low1)
            low2 += a * (low1 - low2)
            val rumble = (low2 * 4f).coerceIn(-1f, 1f)
            val attack = min(1f, i / (RATE * 0.004f))
            val release = min(1f, (n - i) / (RATE * 0.008f))
            val fall = if (p.type == "whoosh") sin(PI.toFloat() * t).pow(1f + p.decay * 2f) else (1f - t).pow(1f + p.decay * 4f)
            val env = attack * release * fall * (1f + p.punch * max(0f, 1f - t * 8f))
            val noise = p.noise.coerceIn(0f, if (p.type == "whoosh") WHOOSH_NOISE_MAX else NOISE_MAX)
            out[i] = (tone * (1f - noise) + rumble * noise) * env
        }
        return scaled(Sound(out, RATE), p.volume.coerceIn(0f, 1f) * 0.95f)
    }

    private fun peak(s: Sound): Float { var m = 0f; for (v in s.data) m = max(m, abs(v)); return m }

    private fun scaled(s: Sound, to: Float): Sound {
        val m = peak(s)
        return if (m <= 0f) s else Sound(FloatArray(s.data.size) { s.data[it] * to / m }, s.rate)
    }

    /** 12.2.0 beta 27: a short fade at both ends (10 ms by default, at most a quarter of the sound each) so that a looped sound does not click. */
    fun loopEnds(s: Sound, ms: Float = 10f): Sound {
        val n = s.data.size
        require(n > 0) { "The sound is empty" }
        val k = min(max(1, (s.rate * ms / 1000f).toInt()), max(1, n / 4))
        return Sound(FloatArray(n) { i -> s.data[i] * min(1f, min(i.toFloat() / k, (n - 1 - i).toFloat() / k)) }, s.rate)
    }

    /** 12.2.0 beta 27: cut down to a peak of 0.95 when louder, never made louder, so it cannot clip. */
    private fun limited(s: Sound): Sound = if (peak(s) > 0.95f) scaled(s, 0.95f) else s

    private fun resampled(s: Sound, rate: Int): Sound {
        if (s.rate == rate) return s
        val n = (s.data.size.toLong() * rate / s.rate).toInt().coerceAtLeast(1)
        val step = s.rate.toDouble() / rate
        return Sound(FloatArray(n) { at(s.data, it * step) }, rate)
    }

    /** One voice of a remix: the pitch changes by [pitch] (0.5 to 2, the length changes with it) and the loudness by [volume] (0 to 2). */
    private fun voice(s: Sound, pitch: Float, volume: Float): Sound =
        edit(edit(s, "speed", pitch.coerceIn(0.5f, 2f)), "volume", volume.coerceIn(0f, 2f))

    /**
     * 12.2.0 beta 27, remix_sound: [base] at [pitch] and [volume], with a second sound [layer] laid over it after [layerDelay] seconds.
     * The result has the rate of [base] and is at most MAX_IMPORT_SECONDS long.
     */
    fun mix(base: Sound, pitch: Float = 1f, volume: Float = 1f, layer: Sound? = null, layerPitch: Float = 1f, layerVolume: Float = 0.8f, layerDelay: Float = 0f): Sound {
        val a = voice(base, pitch, volume)
        if (layer == null) return limited(a)
        val b = resampled(voice(layer, layerPitch, layerVolume), a.rate)
        val gap = (layerDelay.coerceIn(0f, 1f) * a.rate).toInt()
        val total = min(max(a.data.size, gap + b.data.size).toLong(), (a.rate * MAX_IMPORT_SECONDS).toLong()).toInt()
        val out = FloatArray(total)
        for (i in a.data.indices) if (i < total) out[i] += a.data[i]
        for (i in b.data.indices) if (gap + i < total) out[gap + i] += b.data[i]
        return limited(Sound(out, a.rate))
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
        var diff = 0.0
        for (i in 0 until n) {
            val v = s.data[i]
            sum += v.toDouble() * v
            if (abs(v) >= 0.999f) clipped++
            if (i > 0) {
                if ((v >= 0f) != (s.data[i - 1] >= 0f)) crossings++
                val d = (v - s.data[i - 1]).toDouble()
                diff += d * d
            }
        }
        // 12.2.0 beta 27: how much of the energy is in the high frequencies (0.02 for a 1 kHz tone, about 2 for white noise)
        val rough = if (sum > 0.0) diff / sum else 0.0
        val levels = " .:-=+*#"
        val wave = (0 until 32).map { c ->
            var m = 0f
            for (i in (c.toLong() * n / 32).toInt() until ((c + 1L) * n / 32).toInt()) m = max(m, abs(s.data[i]))
            levels[(m * (levels.length - 1)).toInt().coerceIn(0, levels.length - 1)]
        }.joinToString("")
        val noisy = crossings.toFloat() / n > 0.3f
        return String.format(java.util.Locale.US, "length %.2f s, %d Hz mono, peak %.2f, rms %.2f, clipped samples %d\nloudness over time: [%s]",
            s.seconds, s.rate, peak(s), sqrt(sum / n), clipped, wave) +
            when {
                noisy || rough > 0.6 -> "\nWarning: this sounds like plain noise. Lower noise or pitch."
                rough > 0.25 -> "\nWarning: harsh and hissy, with a lot of high frequencies. Lower the pitch or noise, or use a smoother wave."
                else -> ""
            }
    }
}
