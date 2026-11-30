package com.expressive.keyboard

/**
 * Key accuracy heatmap (12.0.0 beta, opt-in): for each key, how often it was pressed, how often it was erased at once (a likely
 * miss) and where on the key the finger lands on average. Only counts and averages are kept, never the typed text or the order of
 * keys. Pure logic, see KeyAccuracyTest.
 */
internal class KeyAccuracy {
    class Stat(var n: Int = 0, var fixed: Int = 0, var sumDx: Float = 0f, var sumDy: Float = 0f)

    data class Row(val key: String, val presses: Int, val missRate: Float, val meanDx: Float, val meanDy: Float)

    private val stats = HashMap<String, Stat>()
    private var lastKey: String? = null
    private var lastAt = 0L

    val total: Int get() = stats.values.sumOf { it.n }
    val isEmpty: Boolean get() = stats.isEmpty()

    @Synchronized
    fun press(key: String, dx: Float?, dy: Float?, now: Long) {
        if (key.length != 1) { lastKey = null; return }
        val s = stats.getOrPut(key) { Stat() }
        s.n++
        if (dx != null && dy != null && dx.isFinite() && dy.isFinite()) { s.sumDx += dx.coerceIn(-1f, 1f); s.sumDy += dy.coerceIn(-1f, 1f) }
        lastKey = key
        lastAt = now
    }

    /** Backspace right after a key press counts that key as a likely miss (once per press). */
    @Synchronized
    fun backspace(now: Long) {
        val k = lastKey ?: return
        lastKey = null
        if (now - lastAt <= WINDOW_MS) stats[k]?.let { if (it.fixed < it.n) it.fixed++ }
    }

    /** Keys with at least [minPresses] presses, the most missed first. */
    @Synchronized
    fun rows(minPresses: Int = 20): List<Row> = stats.entries
        .filter { it.value.n >= minPresses }
        .map { (k, s) -> Row(k, s.n, s.fixed.toFloat() / s.n, s.sumDx / s.n, s.sumDy / s.n) }
        .sortedByDescending { it.missRate }

    @Synchronized
    fun clear() { stats.clear(); lastKey = null }

    /** One line per key: `key<TAB>presses<TAB>fixed<TAB>sumDx<TAB>sumDy`. */
    @Synchronized
    fun serialize(): String = stats.entries.sortedBy { it.key }.joinToString("\n") { (k, s) -> "$k\t${s.n}\t${s.fixed}\t${s.sumDx}\t${s.sumDy}" }

    @Synchronized
    fun load(text: String) {
        stats.clear()
        for (line in text.lineSequence()) {
            val p = line.split('\t')
            if (p.size != 5 || p[0].length != 1) continue
            val n = p[1].toIntOrNull() ?: continue
            val f = p[2].toIntOrNull() ?: continue
            val dx = p[3].toFloatOrNull() ?: continue
            val dy = p[4].toFloatOrNull() ?: continue
            if (n < 0 || f < 0 || f > n) continue
            stats[p[0]] = Stat(n, f, dx, dy)
        }
    }

    companion object {
        const val WINDOW_MS = 1500L

        fun direction(dx: Float, dy: Float): String {
            val h = when { dx > 0.12f -> "right"; dx < -0.12f -> "left"; else -> "" }
            val v = when { dy > 0.12f -> "low"; dy < -0.12f -> "high"; else -> "" }
            return when {
                h.isEmpty() && v.isEmpty() -> "centred"
                h.isEmpty() -> v
                v.isEmpty() -> h
                else -> "$v $h"
            }
        }
    }
}
