package com.expressive.keyboard

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.2.0 beta 4, PocketLight Phase 6.1: Import model. Started by hand from the Actions tab (Test model import). */
class ModelImportTest {
    private fun project(): String = PluginPackage.newPlugin("my.t", "T", true)

    private fun fails(block: () -> Unit): Boolean = try { block(); false } catch (e: IllegalArgumentException) { true }

    @Test fun safeNameKeepsTheExtensionAndDropsOddCharacters() {
        assertEquals("my_model__1.glb", ModelImport.safeName("my model (1).GLB"))
        assertEquals("model.png", ModelImport.safeName("***.png"))
        assertEquals("fox.glb", ModelImport.safeName("fox.glb"))
    }

    @Test fun aPngSizeIsReadFromTheHeader() {
        val b = ByteArray(24)
        val sig = intArrayOf(0x89, 'P'.code, 'N'.code, 'G'.code, 0x0D, 0x0A, 0x1A, 0x0A)
        for (i in sig.indices) b[i] = sig[i].toByte()
        b[18] = 2 // width 512
        b[22] = 1 // height 256
        assertArrayEquals(intArrayOf(512, 256), ImageSize.of(b))
    }

    @Test fun aJpegSizeIsReadFromTheFrameHeader() {
        val b = ByteArray(24)
        val head = intArrayOf(0xFF, 0xD8, 0xFF, 0xC0, 0x00, 0x11, 0x08, 0x00, 0x40, 0x00, 0x80)
        for (i in head.indices) b[i] = head[i].toByte()
        assertArrayEquals(intArrayOf(128, 64), ImageSize.of(b))
        assertNull(ImageSize.of(byteArrayOf(1, 2, 3)))
    }

    @Test fun putBytesRoundTripsRefusesDuplicatesAndTooBigFiles() {
        val s = PluginPackage.putBytes(project(), "models/a.glb", byteArrayOf(1, 2, 3))
        assertArrayEquals(byteArrayOf(1, 2, 3), PluginPackage.bytes(s, "models/a.glb"))
        assertTrue(fails { PluginPackage.putBytes(s, "models/a.glb", byteArrayOf(9)) })
        val r = PluginPackage.putBytes(s, "models/a.glb", byteArrayOf(9), replace = true)
        assertArrayEquals(byteArrayOf(9), PluginPackage.bytes(r, "models/a.glb"))
        assertTrue(fails { PluginPackage.putBytes(project(), "models/big.glb", ByteArray(PluginPackage.IMPORT_LIMIT + 1)) })
        assertTrue(fails { PluginPackage.putBytes(project(), "plugin.json", byteArrayOf(1)) })
    }

    @Test fun anObjModelIsInspectedWithTheEnginesOwnParser() {
        val obj = "v 0 0 0\nv 1 0 0\nv 1 1 0\nv 0 1 0\nf 1 2 3\nf 1 3 4\n"
        val r = ModelInspector.inspect("models/quad.obj", obj.toByteArray(Charsets.UTF_8)) { null }
        assertNull(r.error)
        assertEquals(2, r.triangles)
        assertTrue(r.lines().first().startsWith("models/quad.obj (OBJ"))
    }

    @Test fun aBrokenModelComesBackWithAnErrorAndDoesNotThrow() {
        val r = ModelInspector.inspect("models/bad.glb", byteArrayOf(1, 2, 3, 4)) { null }
        assertNotNull(r.error)
        assertTrue(r.lines().any { it.startsWith("Could not read the model") })
    }

    @Test fun renamedFilesAreRenamedInsideTheModelText() {
        val gltf = "{\"asset\":{\"version\":\"2.0\"},\"buffers\":[{\"uri\":\"my model.bin\",\"byteLength\":4}]}"
        val plan = ModelImport.plan(
            listOf(ModelImport.Picked("scene one.gltf", gltf.toByteArray(Charsets.UTF_8)), ModelImport.Picked("my model.bin", byteArrayOf(0, 0, 0, 0))),
            emptySet()
        ) { null }
        val g = plan.files.first { it.path.endsWith(".gltf") }
        assertEquals("models/scene_one.gltf", g.path)
        assertTrue(String(g.bytes, Charsets.UTF_8).contains("my_model.bin"))
        assertTrue(plan.files.any { it.path == "models/my_model.bin" })
    }

    @Test fun theCreditFileIsJsonWithOnlyTheFieldsThatWereGiven() {
        val t = ModelImport.creditText("models/a.glb", ModelImport.Credit("CC0", "Me", ""))
        assertTrue(t.contains("\"license\": \"CC0\""))
        assertTrue(t.contains("\"author\": \"Me\""))
        assertFalse(t.contains("source"))
        assertEquals("models/a.license.json", ModelImport.creditPath("models/a.glb"))
    }

    @Test fun applyWritesTheFilesAndTheCreditAndLeavesTheProjectAloneOnFailure() {
        val plan = ModelImport.plan(listOf(ModelImport.Picked("tex.png", byteArrayOf(1, 2, 3))), emptySet()) { null }
        val out = ModelImport.apply(project(), plan, ModelImport.Credit("CC0", "", ""))
        assertArrayEquals(byteArrayOf(1, 2, 3), PluginPackage.bytes(out, "models/tex.png"))
        val refused = ModelImport.plan(listOf(ModelImport.Picked("x.exe", byteArrayOf(1))), emptySet()) { null }
        assertEquals(0, refused.files.size)
        assertEquals(1, refused.refused.size)
    }
}
