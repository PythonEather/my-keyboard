package com.expressive.keyboard

import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.IntBuffer
import java.nio.channels.FileChannel

/**
 * Пары слов из Google Books Ngrams (dict/<code>_bi.txt): что идёт за предыдущим словом и насколько вероятно.
 * Строка файла: «слово следующее/вес следующее/вес …», вес = round(-2·ln P), варианты по убыванию вероятности.
 *
 * 12.1.0 alpha 19: the arrays are buffers, so a model that was built once can be saved (see [save]) and later read straight
 * from the file, memory-mapped ([load]): no text to read and parse, and the numbers do not sit in the Java heap. The words are
 * kept as UTF-8 bytes in sorted order (one byte array and one offset array, not one String each). A model built from text
 * answers exactly like the one before alpha 19 did.
 */
class BigramModel private constructor(
    private val words: ByteBuffer,
    private val wordStarts: IntBuffer,
    private val prevs: IntBuffer,
    private val starts: IntBuffer,
    private val nexts: IntBuffer,
    private val weights: ByteBuffer
) {
    /** How many different words (and contexts) the model knows, how many rows (a word that is followed by something) and how many pairs. */
    val wordCount: Int get() = wordStarts.limit() - 1
    val rowCount: Int get() = prevs.limit()
    val pairCount: Int get() = nexts.limit()

    constructor(lines: List<String>) : this(Packed(lines))

    private constructor(p: Packed) : this(
        ByteBuffer.wrap(p.words), IntBuffer.wrap(p.wordStarts), IntBuffer.wrap(p.prevs),
        IntBuffer.wrap(p.starts), IntBuffer.wrap(p.nexts), ByteBuffer.wrap(p.weights)
    )

    /** What the text of a model turns into: the same arrays that a saved file holds. */
    private class Packed(lines: List<String>) {
        val words: ByteArray
        val wordStarts: IntArray
        val prevs: IntArray
        val starts: IntArray
        val nexts: IntArray
        val weights: ByteArray

        init {
            val rows = lines.mapNotNull { l -> l.split(' ').takeIf { it.size >= 2 } }
            val all = HashSet<String>()
            for (r in rows) {
                all += r[0]
                for (i in 1 until r.size) all += r[i].substringBefore('/')
            }
            val encoded = all.map { it to it.toByteArray(Charsets.UTF_8) }.sortedWith { x, y -> compareBytes(x.second, y.second) }
            val ids = HashMap<String, Int>(encoded.size * 2)
            wordStarts = IntArray(encoded.size + 1)
            var total = 0
            encoded.forEachIndexed { i, (w, b) -> ids[w] = i; wordStarts[i] = total; total += b.size }
            wordStarts[encoded.size] = total
            words = ByteArray(total).also { out ->
                var k = 0
                for ((_, b) in encoded) { System.arraycopy(b, 0, out, k, b.size); k += b.size }
            }
            val sorted = rows.sortedBy { ids.getValue(it[0]) }
            val pairs = sorted.sumOf { it.size - 1 }
            prevs = IntArray(sorted.size)
            starts = IntArray(sorted.size + 1)
            nexts = IntArray(pairs)
            weights = ByteArray(pairs)
            var k = 0
            sorted.forEachIndexed { n, r ->
                prevs[n] = ids.getValue(r[0])
                starts[n] = k
                for (i in 1 until r.size) {
                    val cut = r[i].lastIndexOf('/')
                    nexts[k] = ids[r[i].substring(0, cut)] ?: -1
                    weights[k] = (r[i].substring(cut + 1).toIntOrNull() ?: 40).toByte()
                    k++
                }
            }
            starts[sorted.size] = k
        }
    }

    /** The place of a word in the sorted list, or a negative number. The word is compared as UTF-8 bytes. */
    private fun idOf(w: String): Int {
        val q = w.toByteArray(Charsets.UTF_8)
        var lo = 0
        var hi = wordCount - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val c = compareAt(mid, q)
            when {
                c < 0 -> lo = mid + 1
                c > 0 -> hi = mid - 1
                else -> return mid
            }
        }
        return -(lo + 1)
    }

    private fun compareAt(n: Int, q: ByteArray): Int {
        val s = wordStarts.get(n)
        val len = wordStarts.get(n + 1) - s
        val m = if (len < q.size) len else q.size
        for (i in 0 until m) {
            val d = (words.get(s + i).toInt() and 0xFF) - (q[i].toInt() and 0xFF)
            if (d != 0) return d
        }
        return len - q.size
    }

    private fun wordAt(id: Int): String {
        val s = wordStarts.get(id)
        val len = wordStarts.get(id + 1) - s
        val b = ByteArray(len)
        for (i in 0 until len) b[i] = words.get(s + i)
        return String(b, Charsets.UTF_8)
    }

    private fun row(prev: String): Int {
        val id = idOf(prev)
        if (id < 0) return -1
        var lo = 0
        var hi = prevs.limit() - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val v = prevs.get(mid)
            when {
                v < id -> lo = mid + 1
                v > id -> hi = mid - 1
                else -> return mid
            }
        }
        return -1
    }

    /** -ln P(w | prev) или отрицательное, если такой пары в модели нет. */
    fun cost(prev: String, w: String): Float {
        val r = row(prev)
        if (r < 0) return -1f
        val id = idOf(w)
        if (id < 0) return -1f
        for (i in starts.get(r) until starts.get(r + 1)) if (nexts.get(i) == id) return weights.get(i) / 2f
        return -1f
    }

    fun known(prev: String): Boolean = row(prev) >= 0

    /** Следующие слова по убыванию вероятности. */
    fun next(prev: String): List<String> {
        val r = row(prev)
        if (r < 0) return emptyList()
        return (starts.get(r) until starts.get(r + 1)).mapNotNull { i -> nexts.get(i).takeIf { it >= 0 }?.let { wordAt(it) } }
    }

    /** The model as a file that [load] can map: written to a temporary name by the caller and renamed, never changed in place. */
    fun save(file: File) {
        DataOutputStream(file.outputStream().buffered()).use { o ->
            val wordBytes = ByteArray(words.limit()).also { b -> words.duplicate().also { it.clear(); it.get(b) } }
            o.writeInt(MAGIC)
            o.writeInt(FORMAT)
            o.writeInt(wordCount)
            o.writeInt(prevs.limit())
            o.writeInt(nexts.limit())
            o.writeInt(wordBytes.size)
            o.write(wordBytes)
            o.write(ByteArray(pad(wordBytes.size)))
            writeInts(o, wordStarts)
            writeInts(o, prevs)
            writeInts(o, starts)
            writeInts(o, nexts)
            o.write(ByteArray(weights.limit()).also { b -> weights.duplicate().also { it.clear(); it.get(b) } })
        }
    }

    private fun writeInts(o: DataOutputStream, v: IntBuffer) {
        val chunk = 16384
        val src = v.duplicate().also { it.clear() }
        val buf = ByteBuffer.allocate(chunk * 4).order(ByteOrder.BIG_ENDIAN)
        val tmp = IntArray(chunk)
        while (src.hasRemaining()) {
            val n = minOf(chunk, src.remaining())
            src.get(tmp, 0, n)
            buf.clear()
            buf.asIntBuffer().put(tmp, 0, n)
            o.write(buf.array(), 0, n * 4)
        }
    }

    companion object {
        private const val MAGIC = 0x42474D31 // "BGM1"
        /** Bump when the layout changes: an older file is then ignored and the model is built from the text again. */
        private const val FORMAT = 1
        private const val HEADER = 24

        private fun pad(n: Int) = (4 - (n and 3)) and 3

        fun compareBytes(a: ByteArray, b: ByteArray): Int {
            val n = if (a.size < b.size) a.size else b.size
            for (i in 0 until n) {
                val d = (a[i].toInt() and 0xFF) - (b[i].toInt() and 0xFF)
                if (d != 0) return d
            }
            return a.size - b.size
        }

        /**
         * null: no file, another format, or cut off (then the caller builds the model from the text). The file is mapped, not read
         * into the heap; the mapping stays valid after the file is closed or deleted. The size is checked against the header before
         * anything is read, so a cut-off file is rebuilt and never read past its end.
         */
        fun load(file: File): BigramModel? = runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val length = raf.channel.size()
                if (length < HEADER || length > Int.MAX_VALUE) return null
                val map = raf.channel.map(FileChannel.MapMode.READ_ONLY, 0, length).order(ByteOrder.BIG_ENDIAN)
                if (map.getInt() != MAGIC || map.getInt() != FORMAT) return null
                val nWords = map.getInt()
                val nRows = map.getInt()
                val nPairs = map.getInt()
                val wordLen = map.getInt()
                if (nWords < 0 || nRows < 0 || nPairs < 0 || wordLen < 0) return null
                val intsBytes = 4L * ((nWords + 1L) + nRows + (nRows + 1L) + nPairs)
                val expected = HEADER + wordLen.toLong() + pad(wordLen) + intsBytes + nPairs
                if (expected != length) return null
                fun slice(from: Long, size: Long): ByteBuffer = map.duplicate().let { d ->
                    d.position(from.toInt()); d.limit((from + size).toInt()); d.slice().order(ByteOrder.BIG_ENDIAN)
                }
                var at = HEADER.toLong()
                val words = slice(at, wordLen.toLong()); at += wordLen + pad(wordLen)
                val wordStarts = slice(at, 4L * (nWords + 1)).asIntBuffer(); at += 4L * (nWords + 1)
                val prevs = slice(at, 4L * nRows).asIntBuffer(); at += 4L * nRows
                val starts = slice(at, 4L * (nRows + 1)).asIntBuffer(); at += 4L * (nRows + 1)
                val nexts = slice(at, 4L * nPairs).asIntBuffer(); at += 4L * nPairs
                val weights = slice(at, nPairs.toLong())
                // the offsets must stay inside the file: one look at the ends is enough to catch a file from another program
                if (wordStarts.get(0) != 0 || wordStarts.get(nWords) != wordLen || starts.get(nRows) != nPairs) return null
                BigramModel(words, wordStarts, prevs, starts, nexts, weights)
            }
        }.getOrNull()
    }
}

/** 12.1.0 alpha 19: how each word-pair model was loaded in this run (from the saved file or from the text) and how long it took. Shown in the Diagnostics report. */
object DictLoadStats {
    class Entry(val name: String, val how: String, val ms: Long, val pairs: Int, val fileBytes: Long)

    private val list = java.util.concurrent.CopyOnWriteArrayList<Entry>()

    fun add(name: String, how: String, ms: Long, pairs: Int, fileBytes: Long) {
        list += Entry(name, how, ms, pairs, fileBytes)
        while (list.size > 12) list.removeAt(0)
    }

    fun lines(): List<String> = list.map { e ->
        "${e.name}: ${e.how}, ${e.ms} ms, ${e.pairs} pairs" + if (e.fileBytes > 0) ", file ${e.fileBytes / 1024} KB" else ""
    }
}
