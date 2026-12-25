package com.expressive.keyboard

import android.content.Context
import androidx.compose.ui.geometry.Offset
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

// 12.2.1 beta 10. The native part and the word scoring come from upstream Expressive Keyboard 11.3.4 (MIT).

internal object NeuralSwipeNative {
    @Volatile var loaded: Boolean = false
        private set

    init {
        loaded = runCatching {
            System.loadLibrary("materialboard_swipe")
            true
        }.getOrDefault(false)
    }

    @JvmStatic external fun nativeLoad(modelBytes: ByteArray): Long
    @JvmStatic external fun nativeSteps(handle: Long): Int
    @JvmStatic external fun nativeFree(handle: Long)
    @JvmStatic external fun nativeForward(
        handle: Long,
        traceX: FloatArray,
        traceY: FloatArray,
        traceT: DoubleArray,
        keyLabels: IntArray,
        keyCx: FloatArray,
        keyCy: FloatArray,
        keyHw: FloatArray,
        keyHh: FloatArray,
        aspect: Float
    ): FloatArray?
}

/**
 * The geometric decoder finds the candidate words, the neural net puts them in order. Any failure (no library, no model,
 * a layout it cannot score) leaves the order as it was.
 */
internal object NeuralSwipe {
    /** How much the geometric order (which holds word frequency and context) counts against the net. A first guess, not tuned. */
    private const val ORDER_WEIGHT = 1.5f

    private var handle = 0L
    private var tried = false

    @Synchronized
    fun rerank(context: Context, words: List<String>, path: List<Offset>, keys: Map<Char, Offset>, keyWidth: Float): List<String> =
        runCatching { order(context, words, path, keys, keyWidth) }.getOrDefault(words)

    private fun load(context: Context): Long {
        if (!tried) {
            tried = true
            if (NeuralSwipeNative.loaded) {
                handle = NeuralSwipeNative.nativeLoad(context.assets.open("ml/swipe-model.bin").use { it.readBytes() })
            }
        }
        return handle
    }

    private fun order(context: Context, words: List<String>, path: List<Offset>, keys: Map<Char, Offset>, keyWidth: Float): List<String> {
        if (words.size < 2 || path.size < 2 || keys.size < 8 || keyWidth <= 0f) return words
        val h = load(context)
        if (h == 0L) return words
        val (px, py) = GlideDecoder.pitch(keys, keyWidth)
        val hw = max(keyWidth * 0.5f, px * 0.45f)
        val hh = max(py * 0.45f, keyWidth * 0.45f)
        val minX = keys.values.minOf { it.x } - hw
        val minY = keys.values.minOf { it.y } - hh
        val w = (keys.values.maxOf { it.x } + hw - minX).coerceAtLeast(1f)
        val t = (keys.values.maxOf { it.y } + hh - minY).coerceAtLeast(1f)
        val letters = keys.keys.toList()
        val labels = IntArray(letters.size) { letters[it].code }
        val logProbs = NeuralSwipeNative.nativeForward(
            h,
            FloatArray(path.size) { (path[it].x - minX) / w },
            FloatArray(path.size) { (path[it].y - minY) / t },
            DoubleArray(path.size) { it * 8.0 },
            labels,
            FloatArray(letters.size) { (keys.getValue(letters[it]).x - minX) / w },
            FloatArray(letters.size) { (keys.getValue(letters[it]).y - minY) / t },
            FloatArray(letters.size) { hw / w },
            FloatArray(letters.size) { hh / t },
            t / w
        ) ?: return words
        val stride = labels.size + 1
        val steps = logProbs.size / stride
        if (steps < 4 || logProbs.size % stride != 0) return words
        val scores = words.map { score(it, logProbs, labels, stride, steps) }
        if (scores[0] == null) return words
        return words.indices.sortedByDescending { i ->
            val s = scores[i]
            if (s == null || s.isNaN()) -Float.MAX_VALUE else s - ORDER_WEIGHT * ln(1f + i)
        }.map { words[it] }
    }

    /** CTC log-probability of the word; null when it cannot be scored. */
    private fun score(word: String, logProbs: FloatArray, labels: IntArray, stride: Int, steps: Int): Float? {
        val letters = word.lowercase().filter { it != '\'' && it != '-' }
        if (letters.length !in 2..20) return null
        val states = IntArray(2 * 20 + 1)
        var last = 0
        for (c in letters) {
            var index = labels.indexOf(c.code) + 1
            if (index == 0) index = labels.indexOf(when (c) { 'ё' -> 'е'; 'ъ' -> 'ь'; else -> c }.code) + 1
            if (index == 0) return null
            if (last > 0 && states[last - 1] == index) continue
            states[last + 1] = index
            last += 2
        }
        if (last < 4) return null
        val row = DoubleArray(last + 1)
        row[0] = 1.0
        for (step in 0 until steps) {
            for (i in min(last, step * 2 + 1) downTo 1) {
                var from = row[i] + row[i - 1]
                if (i > 1 && i % 2 == 1) from += row[i - 2]
                row[i] = from * exp(logProbs[step * stride + states[i]].toDouble())
            }
            row[0] *= exp(logProbs[step * stride].toDouble())
        }
        return ln(row[last] + row[last - 1]).toFloat()
    }
}
