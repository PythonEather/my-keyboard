package com.expressive.keyboard

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.IdentityHashMap
import java.util.zip.CRC32

/*
 * 12.1.0 beta 49 (PocketLight Phase 2, step 1): the pack file, `.plpack`. It holds models that are already converted to the engine's own
 * [ModelData], so a game start reads numbers instead of parsing a .glb. No Android classes here, so it is unit-tested on a plain JVM.
 * Nothing calls it yet: loading from a pack and the Studio screen that makes one come in the next steps.
 *
 * Layout (all numbers little-endian):
 *   header, 16 bytes: "PLPK", major (u16), minor (u16), item count (i32), offset of the item table (i32)
 *   item data, one block after the other
 *   item table, per item: type (u16), name length (u16), name (UTF-8), source size (i32), source CRC32 (i32), offset (i32), length (i32)
 *
 * Rules that keep old and new files working together:
 *   - A reader refuses a pack whose major version it does not know, and skips items of a type it does not know.
 *   - An item remembers the size and CRC32 of the file it was made from (for example models/golem.glb). When that file changed, the item is
 *     not used, so editing a model in Studio never shows an old copy.
 *   - A model is stored as the engine holds it: parts with materials, skeleton and animation clips. Materials are written once and the parts
 *     point to them, so parts that shared a material still share it after reading. Textures keep their original PNG or JPEG bytes inside
 *     the material; compressed textures will be a new item type, so version 1 packs stay valid.
 *   - Anything damaged (short data, a count that does not fit, an index past the vertices) makes the model come back as null, and the caller
 *     loads the original file the old way.
 */
object ModelPack {
    const val MAJOR = 1
    const val MINOR = 0

    /** An item that is a [ModelData]. */
    const val TYPE_MODEL = 1

    /** 12.1.0 beta 52: a compressed picture (see TexturePack). */
    const val TYPE_TEXTURE = 2

    private const val HEADER = 16
    private val MAGIC = byteArrayOf('P'.code.toByte(), 'L'.code.toByte(), 'P'.code.toByte(), 'K'.code.toByte())

    /** One thing in a pack: where it is, and the file it was made from. */
    class Item(val name: String, val type: Int, val sourceSize: Int, val sourceCrc: Int, val offset: Int, val length: Int)

    /** A model to put in a pack: [name] is the path inside the plugin, [source] the bytes of that file, [model] what the loader made of it. */
    class Entry(val name: String, val source: ByteArray, val model: ModelData)

    /** A compressed picture to put in a pack: [source] is the picture file, [data] what TexturePack wrote. */
    class Picture(val name: String, val source: ByteArray, val data: ByteArray)

    /** The checksum of a source file as the pack stores it. */
    fun crcOf(bytes: ByteArray): Int = CRC32().also { it.update(bytes) }.value.toInt()

    /** A pack that was read: the items by name. */
    class Pack internal constructor(private val bytes: ByteArray, val items: Map<String, Item>) {
        fun has(name: String): Boolean = items[name]?.type == TYPE_MODEL

        fun hasPicture(name: String): Boolean = items[name]?.type == TYPE_TEXTURE

        /** The data of the picture [name], or null when there is none or [source] is not the file it was made from. */
        fun picture(name: String, source: ByteArray): ByteArray? {
            val it = items[name] ?: return null
            if (it.type != TYPE_TEXTURE || it.sourceSize != source.size || it.sourceCrc != crcOf(source)) return null
            return bytes.copyOfRange(it.offset, it.offset + it.length)
        }

        /**
         * The model stored for [name], or null when the pack has none, when [source] is not the file it was made from, or when the
         * data is damaged. Null always means: load the file the old way.
         */
        fun model(name: String, source: ByteArray): ModelData? {
            val it = items[name] ?: return null
            if (it.type != TYPE_MODEL) return null
            if (it.sourceSize != source.size || it.sourceCrc != crcOf(source)) return null
            return try {
                ModelReader(ByteBuffer.wrap(bytes, it.offset, it.length).slice().order(ByteOrder.LITTLE_ENDIAN)).model()
            } catch (e: RuntimeException) {
                null
            }
        }
    }

    /** Reads a pack, or null when it is not one, is too short, or has a major version this build does not know. */
    fun read(bytes: ByteArray): Pack? {
        if (bytes.size < HEADER) return null
        for (i in 0 until 4) if (bytes[i] != MAGIC[i]) return null
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if ((b.getShort(4).toInt() and 0xFFFF) != MAJOR) return null
        val count = b.getInt(8)
        val toc = b.getInt(12)
        if (count < 0 || toc < HEADER || toc > bytes.size) return null
        val items = LinkedHashMap<String, Item>()
        try {
            b.position(toc)
            repeat(count) {
                val type = b.getShort().toInt() and 0xFFFF
                val nameLen = b.getShort().toInt() and 0xFFFF
                require(nameLen <= b.remaining())
                val name = String(bytes, b.position(), nameLen, Charsets.UTF_8)
                b.position(b.position() + nameLen)
                val srcSize = b.getInt()
                val srcCrc = b.getInt()
                val off = b.getInt()
                val len = b.getInt()
                require(off >= HEADER && len >= 0 && off.toLong() + len <= toc)
                items[name] = Item(name, type, srcSize, srcCrc, off, len)
            }
        } catch (e: RuntimeException) {
            return null
        }
        return Pack(bytes, items)
    }

    /** Makes a pack of [entries]. Names must be different from each other. */
    fun write(entries: List<Entry>, pictures: List<Picture> = emptyList()): ByteArray {
        require((entries.map { it.name } + pictures.map { it.name }).toSet().size == entries.size + pictures.size) { "pack: the same name twice" }
        val data = Out()
        val placed = ArrayList<Item>()
        for (e in entries) {
            val start = HEADER + data.size
            ModelWriter(data).model(e.model)
            placed += Item(e.name, TYPE_MODEL, e.source.size, crcOf(e.source), start, HEADER + data.size - start)
        }
        for (t in pictures) {
            placed += Item(t.name, TYPE_TEXTURE, t.source.size, crcOf(t.source), HEADER + data.size, t.data.size)
            data.raw(t.data)
        }
        val toc = Out()
        for (it in placed) {
            val nm = it.name.toByteArray(Charsets.UTF_8)
            require(nm.size <= 0xFFFF) { "pack: name too long" }
            toc.u16(it.type); toc.u16(nm.size); toc.raw(nm)
            toc.i32(it.sourceSize); toc.i32(it.sourceCrc); toc.i32(it.offset); toc.i32(it.length)
        }
        val out = Out()
        out.raw(MAGIC); out.u16(MAJOR); out.u16(MINOR); out.i32(placed.size); out.i32(HEADER + data.size)
        out.raw(data.toByteArray()); out.raw(toc.toByteArray())
        return out.toByteArray()
    }

    // ---------------------------------------------------------------- writing

    private class Out {
        private val s = ByteArrayOutputStream()
        val size: Int get() = s.size()
        fun toByteArray(): ByteArray = s.toByteArray()
        fun raw(b: ByteArray) { s.write(b, 0, b.size) }
        fun u8(v: Int) { s.write(v and 255) }
        fun u16(v: Int) { s.write(v and 255); s.write((v ushr 8) and 255) }
        fun i32(v: Int) { s.write(v and 255); s.write((v ushr 8) and 255); s.write((v ushr 16) and 255); s.write((v ushr 24) and 255) }
        fun f32(v: Float) = i32(java.lang.Float.floatToRawIntBits(v))
        fun bytes(b: ByteArray) { i32(b.size); raw(b) }
        fun str(t: String) = bytes(t.toByteArray(Charsets.UTF_8))
        fun floats(a: FloatArray) {
            i32(a.size)
            val bb = ByteBuffer.allocate(a.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            bb.asFloatBuffer().put(a)
            raw(bb.array())
        }
        fun ints(a: IntArray) {
            i32(a.size)
            val bb = ByteBuffer.allocate(a.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            bb.asIntBuffer().put(a)
            raw(bb.array())
        }
        /** Vertex indices: 2 bytes each when every index fits, else 4. The width comes first. */
        fun indices(a: IntArray, vertexCount: Int) {
            i32(a.size)
            if (vertexCount <= 65536) {
                u8(2)
                val bb = ByteBuffer.allocate(a.size * 2).order(ByteOrder.LITTLE_ENDIAN)
                for (v in a) bb.putShort(v.toShort())
                raw(bb.array())
            } else {
                u8(4)
                val bb = ByteBuffer.allocate(a.size * 4).order(ByteOrder.LITTLE_ENDIAN)
                bb.asIntBuffer().put(a)
                raw(bb.array())
            }
        }
    }

    private class ModelWriter(private val o: Out) {
        fun model(m: ModelData) {
            // materials once, in the order the parts meet them
            val ids = IdentityHashMap<ModelMaterial, Int>()
            val list = ArrayList<ModelMaterial>()
            for (p in m.parts) p.material?.let { if (!ids.containsKey(it)) { ids[it] = list.size; list += it } }
            o.i32(list.size)
            for (mat in list) material(mat)
            o.i32(m.parts.size)
            for (p in m.parts) {
                val n = p.vertexCount
                require(p.positions.size == n * 3 && p.normals.size == n * 3 && p.uvs.size == n * 2) { "pack: part arrays do not match" }
                o.u8((if (p.skinned) 1 else 0))
                o.i32(p.material?.let { ids[it] } ?: -1)
                o.i32(n)
                o.floats(p.positions); o.floats(p.normals); o.floats(p.uvs)
                o.indices(p.indices, n)
                if (p.skinned) { o.floats(p.joints!!); o.floats(p.weights!!) }
            }
            val sk = m.skeleton
            o.u8(if (sk != null) 1 else 0)
            if (sk != null) skeleton(sk)
            o.i32(m.clips.size)
            for ((key, clip) in m.clips) {
                o.str(key); o.str(clip.name)
                o.i32(clip.channels.size)
                for (c in clip.channels) {
                    o.i32(c.joint); o.i32(c.path); o.i32(c.interp)
                    o.floats(c.times); o.floats(c.values)
                }
            }
        }

        private fun material(m: ModelMaterial) {
            o.str(m.name)
            for (v in m.color) o.f32(v)
            for (v in m.emissive) o.f32(v)
            o.f32(m.specular); o.f32(m.shininess); o.f32(m.alphaCut)
            var flags = 0
            if (m.doubleSided) flags = flags or 1
            if (m.translucent) flags = flags or 2
            if (m.textureFile != null) flags = flags or 4
            if (m.textureBytes != null) flags = flags or 8
            o.u8(flags)
            m.textureFile?.let { o.str(it) }
            m.textureBytes?.let { o.bytes(it) }
        }

        private fun skeleton(s: Skeleton) {
            o.i32(s.names.size)
            for (n in s.names) o.str(n)
            o.ints(s.parent); o.floats(s.restT); o.floats(s.restR); o.floats(s.restS)
            o.ints(s.palette); o.floats(s.inverseBind); o.floats(s.bake)
        }
    }

    // ---------------------------------------------------------------- reading

    /** Reads one item. Anything that does not fit throws, and [Pack.model] turns that into null. */
    private class ModelReader(private val b: ByteBuffer) {
        private fun u8(): Int = b.get().toInt() and 255
        private fun i32(): Int = b.getInt()
        private fun f32(): Float = b.getFloat()

        /** A length that is not negative and whose data (elemBytes each) still fits in what is left of the item. */
        private fun count(elemBytes: Int): Int {
            val n = i32()
            require(n >= 0 && n.toLong() * elemBytes <= b.remaining()) { "pack: a length does not fit" }
            return n
        }

        private fun bytes(): ByteArray {
            val n = count(1)
            val a = ByteArray(n)
            b.get(a)
            return a
        }

        private fun str(): String = String(bytes(), Charsets.UTF_8)

        private fun floats(): FloatArray {
            val n = count(4)
            val a = FloatArray(n)
            b.asFloatBuffer().get(a)
            b.position(b.position() + n * 4)
            return a
        }

        private fun ints(): IntArray {
            val n = count(4)
            val a = IntArray(n)
            b.asIntBuffer().get(a)
            b.position(b.position() + n * 4)
            return a
        }

        private fun indices(vertexCount: Int): IntArray {
            val n = i32()
            val width = u8()
            require(width == 2 || width == 4) { "pack: bad index width" }
            require(n >= 0 && n.toLong() * width <= b.remaining()) { "pack: a length does not fit" }
            val a = IntArray(n)
            if (width == 2) {
                for (i in 0 until n) a[i] = b.getShort().toInt() and 0xFFFF
            } else {
                b.asIntBuffer().get(a)
                b.position(b.position() + n * 4)
            }
            for (v in a) require(v in 0 until vertexCount) { "pack: an index is past the vertices" }
            return a
        }

        fun model(): ModelData {
            val materials = ArrayList<ModelMaterial>()
            repeat(count(1)) { materials += material() }
            val parts = ArrayList<ModelPart>()
            repeat(count(1)) {
                val skinned = (u8() and 1) != 0
                val mi = i32()
                require(mi == -1 || mi in materials.indices) { "pack: bad material number" }
                val n = i32()
                require(n >= 0 && n.toLong() * 12 <= b.remaining()) { "pack: vertex count does not fit" }
                val pos = floats(); val nrm = floats(); val uv = floats()
                require(pos.size == n * 3 && nrm.size == n * 3 && uv.size == n * 2) { "pack: part arrays do not match" }
                val idx = indices(n)
                var j: FloatArray? = null
                var w: FloatArray? = null
                if (skinned) {
                    j = floats(); w = floats()
                    require(j.size == n * 4 && w.size == n * 4) { "pack: skin arrays do not match" }
                }
                parts += ModelPart(pos, nrm, uv, idx, if (mi >= 0) materials[mi] else null, j, w)
            }
            val sk = if (u8() != 0) skeleton() else null
            val clips = LinkedHashMap<String, AnimClip>()
            repeat(count(1)) {
                val key = str()
                val name = str()
                val channels = ArrayList<AnimChannel>()
                repeat(count(1)) {
                    val joint = i32(); val path = i32(); val interp = i32()
                    val times = floats(); val values = floats()
                    require(path in 0..2 && interp in 0..2) { "pack: bad animation channel" }
                    if (sk != null) require(joint in 0 until sk.size) { "pack: animation joint out of range" }
                    val comps = if (path == AnimChannel.R) 4 else 3
                    require(values.size.toLong() == times.size.toLong() * comps * (if (interp == AnimChannel.CUBIC) 3 else 1)) { "pack: animation keys do not match" }
                    channels += AnimChannel(joint, path, times, values, interp)
                }
                clips[key] = AnimClip(name, channels)
            }
            return ModelData(parts, sk, clips)
        }

        private fun material(): ModelMaterial {
            val name = str()
            val color = FloatArray(4) { f32() }
            val emissive = FloatArray(3) { f32() }
            val specular = f32(); val shininess = f32(); val alphaCut = f32()
            val flags = u8()
            val file = if ((flags and 4) != 0) str() else null
            val tex = if ((flags and 8) != 0) bytes() else null
            return ModelMaterial(name, color, emissive, specular, shininess, file, tex, (flags and 1) != 0, alphaCut, (flags and 2) != 0)
        }

        private fun skeleton(): Skeleton {
            val n = count(4)
            require(n <= Skeleton.MAX_NODES) { "pack: too many nodes" }
            val names = Array(n) { str() }
            val parent = ints(); val restT = floats(); val restR = floats(); val restS = floats()
            val palette = ints(); val inverseBind = floats(); val bake = floats()
            require(parent.size == n && restT.size == n * 3 && restR.size == n * 4 && restS.size == n * 3) { "pack: skeleton arrays do not match" }
            require(inverseBind.size == palette.size * 16 && bake.size == 16) { "pack: skeleton palette does not match" }
            for (i in 0 until n) require(parent[i] == -1 || parent[i] in 0 until i) { "pack: bad parent" }
            for (p in palette) require(p in 0 until n) { "pack: palette entry out of range" }
            return Skeleton(names, parent, restT, restR, restS, palette, inverseBind, bake)
        }
    }
}
