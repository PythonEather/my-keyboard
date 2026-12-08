package com.expressive.keyboard

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/** 12.1.0 beta 49: the pack file (ModelPack.kt) writes a model and gives back the same model, and says null for everything that is not safe to use. */
class ModelPackTest {
    private val source = byteArrayOf(10, 20, 30, 40, 50, 60, 70)

    private fun quad(material: ModelMaterial?) = ModelPart(
        positions = floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f, 1f, 1f, 0f, 0f, 1f, 0f),
        normals = floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f),
        uvs = floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f),
        indices = intArrayOf(0, 1, 2, 0, 2, 3),
        material = material
    )

    private fun sample(): ModelData {
        val stone = ModelMaterial("stone", floatArrayOf(0.5f, 0.25f, 0.125f, 1f), floatArrayOf(0f, 0.1f, 0.2f), 0.3f, 12f, null, byteArrayOf(1, 2, 3, 4, 5), true, 0f, false)
        val glass = ModelMaterial("glass", floatArrayOf(1f, 1f, 1f, 0.5f), floatArrayOf(0f, 0f, 0f), 0.9f, 64f, "tex/a.png", null, false, 0.5f, true)
        val skinned = ModelPart(
            positions = floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f),
            normals = floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f),
            uvs = floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f),
            indices = intArrayOf(0, 1, 2),
            material = glass,
            joints = floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
            weights = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f)
        )
        val skeleton = Skeleton(
            names = arrayOf("root", "arm"),
            parent = intArrayOf(-1, 0),
            restT = floatArrayOf(0f, 0f, 0f, 0f, 1f, 0f),
            restR = floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f),
            restS = floatArrayOf(1f, 1f, 1f, 1f, 1f, 1f),
            palette = intArrayOf(1),
            inverseBind = Mat4.identity(),
            bake = Mat4.identity()
        )
        val move = AnimChannel(1, AnimChannel.T, floatArrayOf(0f, 1f), floatArrayOf(0f, 1f, 0f, 0f, 2f, 0f), AnimChannel.LINEAR)
        val turn = AnimChannel(1, AnimChannel.R, floatArrayOf(0f, 1f), FloatArray(24) { it * 0.5f }, AnimChannel.CUBIC)
        return ModelData(listOf(quad(stone), quad(stone), skinned, quad(null)), skeleton, mapOf("walk" to AnimClip("walk", listOf(move, turn))))
    }

    private fun assertSameModel(a: ModelData, b: ModelData) {
        assertEquals(a.parts.size, b.parts.size)
        for (i in a.parts.indices) {
            val p = a.parts[i]
            val q = b.parts[i]
            assertArrayEquals(p.positions, q.positions, 0f)
            assertArrayEquals(p.normals, q.normals, 0f)
            assertArrayEquals(p.uvs, q.uvs, 0f)
            assertArrayEquals(p.indices, q.indices)
            assertEquals(p.skinned, q.skinned)
            if (p.skinned) {
                assertArrayEquals(p.joints, q.joints, 0f)
                assertArrayEquals(p.weights, q.weights, 0f)
            }
            val m = p.material
            val n = q.material
            if (m == null) assertNull(n) else {
                assertNotNull(n)
                n!!
                assertEquals(m.name, n.name)
                assertArrayEquals(m.color, n.color, 0f)
                assertArrayEquals(m.emissive, n.emissive, 0f)
                assertEquals(m.specular, n.specular, 0f)
                assertEquals(m.shininess, n.shininess, 0f)
                assertEquals(m.textureFile, n.textureFile)
                assertArrayEquals(m.textureBytes, n.textureBytes)
                assertEquals(m.doubleSided, n.doubleSided)
                assertEquals(m.alphaCut, n.alphaCut, 0f)
                assertEquals(m.translucent, n.translucent)
            }
        }
        val s = a.skeleton
        val t = b.skeleton
        if (s == null) assertNull(t) else {
            assertNotNull(t)
            t!!
            assertArrayEquals(s.names, t.names)
            assertArrayEquals(s.parent, t.parent)
            assertArrayEquals(s.restT, t.restT, 0f)
            assertArrayEquals(s.restR, t.restR, 0f)
            assertArrayEquals(s.restS, t.restS, 0f)
            assertArrayEquals(s.palette, t.palette)
            assertArrayEquals(s.inverseBind, t.inverseBind, 0f)
            assertArrayEquals(s.bake, t.bake, 0f)
        }
        assertEquals(a.clips.keys.toList(), b.clips.keys.toList())
        for ((k, c) in a.clips) {
            val d = b.clips[k]!!
            assertEquals(c.name, d.name)
            assertEquals(c.channels.size, d.channels.size)
            for (i in c.channels.indices) {
                val x = c.channels[i]
                val y = d.channels[i]
                assertEquals(x.joint, y.joint)
                assertEquals(x.path, y.path)
                assertEquals(x.interp, y.interp)
                assertArrayEquals(x.times, y.times, 0f)
                assertArrayEquals(x.values, y.values, 0f)
            }
            assertEquals(c.duration, d.duration, 0f)
        }
    }

    private fun packOf(model: ModelData, name: String = "models/golem.glb"): ByteArray = ModelPack.write(listOf(ModelPack.Entry(name, source, model)))

    @Test
    fun aModelComesBackTheSame() {
        val m = sample()
        val pack = ModelPack.read(packOf(m))!!
        assertTrue(pack.has("models/golem.glb"))
        assertSameModel(m, pack.model("models/golem.glb", source)!!)
    }

    @Test
    fun partsThatSharedAMaterialStillShareIt() {
        val back = ModelPack.read(packOf(sample()))!!.model("models/golem.glb", source)!!
        assertSame(back.parts[0].material, back.parts[1].material)
        assertFalse(back.parts[0].material === back.parts[2].material)
    }

    @Test
    fun aModelWithoutSkeletonOrClips() {
        val m = ModelData(listOf(quad(null)))
        val back = ModelPack.read(packOf(m))!!.model("models/golem.glb", source)!!
        assertSameModel(m, back)
        assertNull(back.skeleton)
        assertTrue(back.clips.isEmpty())
    }

    @Test
    fun aBigModelKeepsItsIndices() {
        val n = 70000
        val part = ModelPart(FloatArray(n * 3) { it * 0.001f }, FloatArray(n * 3), FloatArray(n * 2), intArrayOf(0, 69999, 65536, 65535, 1, 2), null)
        val m = ModelData(listOf(part))
        assertSameModel(m, ModelPack.read(packOf(m))!!.model("models/golem.glb", source)!!)
    }

    @Test
    fun aChangedSourceFileIsNotUsed() {
        val pack = ModelPack.read(packOf(sample()))!!
        assertNull(pack.model("models/golem.glb", source.copyOf().also { it[3] = 0 }))
        assertNull(pack.model("models/golem.glb", source + byteArrayOf(1)))
    }

    @Test
    fun aNameThatIsNotInThePackGivesNull() {
        val pack = ModelPack.read(packOf(sample()))!!
        assertNull(pack.model("models/other.glb", source))
        assertFalse(pack.has("models/other.glb"))
    }

    @Test
    fun severalModelsInOnePack() {
        val a = sample()
        val b = ModelData(listOf(quad(null)))
        val srcB = byteArrayOf(9, 9, 9)
        val bytes = ModelPack.write(listOf(ModelPack.Entry("a.glb", source, a), ModelPack.Entry("b.glb", srcB, b)))
        val pack = ModelPack.read(bytes)!!
        assertSameModel(a, pack.model("a.glb", source)!!)
        assertSameModel(b, pack.model("b.glb", srcB)!!)
        assertNull(pack.model("a.glb", srcB))
    }

    @Test
    fun anEmptyPackIsFine() {
        val pack = ModelPack.read(ModelPack.write(emptyList()))!!
        assertTrue(pack.items.isEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun theSameNameTwiceIsRefused() {
        ModelPack.write(listOf(ModelPack.Entry("a.glb", source, sample()), ModelPack.Entry("a.glb", source, sample())))
    }

    @Test
    fun notAPackAndANewerPackAreRefused() {
        assertNull(ModelPack.read(ByteArray(0)))
        assertNull(ModelPack.read(ByteArray(40)))
        val bytes = packOf(sample())
        val newer = bytes.copyOf()
        newer[4] = (ModelPack.MAJOR + 1).toByte()
        assertNull(ModelPack.read(newer))
        val wrongMagic = bytes.copyOf()
        wrongMagic[0] = 'X'.code.toByte()
        assertNull(ModelPack.read(wrongMagic))
    }

    @Test
    fun aMinorVersionStepStillReads() {
        val bytes = packOf(sample())
        bytes[6] = 9
        assertNotNull(ModelPack.read(bytes)!!.model("models/golem.glb", source))
    }

    @Test
    fun anItemOfAnUnknownTypeIsSkipped() {
        val a = sample()
        val bytes = ModelPack.write(listOf(ModelPack.Entry("a.glb", source, a), ModelPack.Entry("b.glb", source, a)))
        val toc = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(12)
        bytes[toc] = 77 // the type of the first item
        val pack = ModelPack.read(bytes)!!
        assertFalse(pack.has("a.glb"))
        assertNull(pack.model("a.glb", source))
        assertSameModel(a, pack.model("b.glb", source)!!)
    }

    @Test
    fun anIndexPastTheVerticesMakesTheModelNull() {
        val bad = ModelPart(quad(null).positions, quad(null).normals, quad(null).uvs, intArrayOf(0, 1, 9), null)
        assertNull(ModelPack.read(packOf(ModelData(listOf(bad))))!!.model("models/golem.glb", source))
    }

    @Test
    fun aCutPackNeverGivesAHalfModel() {
        val bytes = packOf(sample())
        // cut off the end: the item table goes, so reading fails or the items do not fit
        for (cut in intArrayOf(1, 10, 30, bytes.size / 2, bytes.size - 20)) {
            val pack = ModelPack.read(bytes.copyOf(bytes.size - cut))
            assertNull(pack?.model("models/golem.glb", source))
        }
    }

    @Test
    fun damagedDataInsideAnItemGivesNullAndNoCrash() {
        val bytes = packOf(sample())
        val toc = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(12)
        var nulls = 0
        // set a different byte every time inside the data block: each try either still reads a model or gives null, never throws
        for (at in 16 until toc step 7) {
            val c = bytes.copyOf()
            c[at] = 0x7F
            val m = ModelPack.read(c)!!.model("models/golem.glb", source)
            if (m == null) nulls++
        }
        assertTrue(nulls > 0)
    }

    // ------------------------------------------------------------------ a model the real glTF reader made (skin and two clips, as in Scene3dSkinTest)

    private class Bin {
        val bb: ByteBuffer = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN)
        fun at(): Int = bb.position()
        fun f(vararg v: Float): Int { val o = at(); for (x in v) bb.putFloat(x); return o }
        fun b(vararg v: Int): Int { val o = at(); for (x in v) bb.put(x.toByte()); while (at() % 4 != 0) bb.put(0); return o }
        fun s(vararg v: Int): Int { val o = at(); for (x in v) bb.putShort(x.toShort()); while (at() % 4 != 0) bb.put(0); return o }
        fun bytes(): ByteArray = bb.array().copyOf(at())
    }

    private fun armGltf(): ByteArray {
        val bin = Bin()
        val pos = bin.f(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f, 1f, 1f, 0f)
        val jnt = bin.b(0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0)
        val wgt = bin.f(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f)
        val idx = bin.s(0, 1, 2, 1, 3, 2)
        val ibm = bin.f(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, -1f, 0f, 1f)
        val ta = bin.f(0f, 1f)
        val h = sqrt(0.5f)
        val rot = bin.f(0f, 0f, 0f, 1f, 0f, 0f, h, h)
        val tb = bin.f(0f, 1f)
        val tr = bin.f(0f, 1f, 0f, 0f, 3f, 0f)
        val nrm = bin.f(0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f)
        val len = bin.at()
        val b64 = java.util.Base64.getEncoder().encodeToString(bin.bytes())
        fun view(o: Int, l: Int) = """{"buffer":0,"byteOffset":$o,"byteLength":$l}"""
        fun acc(v: Int, ct: Int, count: Int, type: String) = """{"bufferView":$v,"componentType":$ct,"count":$count,"type":"$type"}"""
        val json = """
        {"asset":{"version":"2.0"},
         "scene":0,"scenes":[{"nodes":[0,2]}],
         "nodes":[{"name":"body","mesh":0,"skin":0,"translation":[5,0,0]},{"name":"tip","translation":[0,1,0]},{"name":"root","children":[1]}],
         "skins":[{"joints":[2,1],"inverseBindMatrices":4}],
         "meshes":[{"primitives":[{"attributes":{"POSITION":0,"NORMAL":9,"JOINTS_0":1,"WEIGHTS_0":2},"indices":3}]}],
         "animations":[
           {"name":"bend","samplers":[{"input":5,"output":6,"interpolation":"LINEAR"}],"channels":[{"sampler":0,"target":{"node":2,"path":"rotation"}}]},
           {"name":"slide","samplers":[{"input":7,"output":8}],"channels":[{"sampler":0,"target":{"node":1,"path":"translation"}}]}],
         "accessors":[${acc(0, 5126, 4, "VEC3")},${acc(1, 5121, 4, "VEC4")},${acc(2, 5126, 4, "VEC4")},${acc(3, 5123, 6, "SCALAR")},${acc(4, 5126, 2, "MAT4")},
           ${acc(5, 5126, 2, "SCALAR")},${acc(6, 5126, 2, "VEC4")},${acc(7, 5126, 2, "SCALAR")},${acc(8, 5126, 2, "VEC3")},${acc(9, 5126, 4, "VEC3")}],
         "bufferViews":[${view(pos, 48)},${view(jnt, 16)},${view(wgt, 64)},${view(idx, 12)},${view(ibm, 128)},${view(ta, 8)},${view(rot, 32)},${view(tb, 8)},${view(tr, 24)},${view(nrm, 48)}],
         "buffers":[{"byteLength":$len,"uri":"data:application/octet-stream;base64,$b64"}]}
        """.trimIndent()
        return json.toByteArray(Charsets.UTF_8)
    }

    @Test
    fun aModelFromTheRealGltfReaderComesBackTheSame() {
        val file = armGltf()
        val parsed = GltfParser.parse(file) { null }
        assertTrue(parsed.skeleton != null && parsed.clips.size == 2)
        val bytes = ModelPack.write(listOf(ModelPack.Entry("arm.gltf", file, parsed)))
        assertSameModel(parsed, ModelPack.read(bytes)!!.model("arm.gltf", file)!!)
    }

    @Test
    fun theStorePacksAModelAndGivesItBack() {
        val file = armGltf()
        val dir = java.io.File(System.getProperty("java.io.tmpdir"), "plpack-test-" + System.nanoTime())
        val out = PackStore.file(dir, "user.a/b")
        assertEquals(1 to 0, PackStore.build(out, listOf("models/arm.gltf", "main.lua")) { file })
        assertSameModel(GltfParser.parse(file) { null }, PackStore.model(dir, "user.a/b", "models/arm.gltf", file) { null }!!)
        assertNull(PackStore.model(dir, "user.a/b", "models/arm.gltf", source) { null })
        dir.deleteRecursively()
    }

    @Test
    fun anObjIsPackedAndAnEditedMtlIsNoticed() {
        val obj = "mtllib t.mtl\nv 0 0 0\nv 1 0 0\nv 0 1 0\nusemtl red\nf 1 2 3\n".toByteArray()
        val files = hashMapOf("m/t.obj" to obj, "m/t.mtl" to "newmtl red\nKd 1 0 0\n".toByteArray())
        val dir = java.io.File(System.getProperty("java.io.tmpdir"), "plpack-obj-" + System.nanoTime())
        assertEquals(1 to 0, PackStore.build(PackStore.file(dir, "p"), files.keys) { files[it] })
        assertSameModel(ModelLoader.load("m/t.obj") { files[it] }, PackStore.model(dir, "p", "m/t.obj", obj) { files[it] }!!)
        files["m/t.mtl"] = "newmtl red\nKd 0 1 0\n".toByteArray()
        assertNull(PackStore.model(dir, "p", "m/t.obj", obj) { files[it] })
        dir.deleteRecursively()
    }

    @Test
    fun materialFileNamesAreFound() {
        val obj = "# mtllib no.mtl\r\n  mtllib a b.mtl \r\nv 0 0 0\nmtllibx c.mtl\n\tmtllib\td.mtl".toByteArray()
        assertEquals(listOf("a b.mtl", "d.mtl"), PackStore.materialFiles(obj))
    }

    @Test
    fun pictureGoesThroughThePack() {
        val levels = (0 until TexturePack.levelCount(8, 4)).map { i -> ByteArray(TexturePack.levelBytes(TexturePack.side(8, i), TexturePack.side(4, i))) { it.toByte() } }
        val dir = java.io.File(System.getProperty("java.io.tmpdir"), "plpack-pic-" + System.nanoTime())
        assertEquals(0 to 0, PackStore.build(PackStore.file(dir, "p"), listOf("a.png"), { TexturePack.Image(8, 4, levels) }) { source })
        val got = PackStore.picture(dir, "p", "a.png", source)!!
        assertEquals(8, got.width)
        assertEquals(levels.size, got.levels.size)
        for (i in levels.indices) assertArrayEquals(levels[i], got.levels[i])
        assertNull(PackStore.picture(dir, "p", "a.png", byteArrayOf(1)))
        dir.deleteRecursively()
    }
}
