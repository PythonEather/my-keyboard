package com.expressive.keyboard

import org.json.JSONArray
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.2.0 beta 39, PocketLight Model editor: UV unwrap and texture painting (MeshTex), bones (MeshRig), and the .glb of both. Started by hand from the Actions tab (Test mesh editor). */
class MeshTexRigTest {
    private val blue = 0x336699

    private fun box(): EditMesh = MeshPrims.build("box", blue)

    private fun rig(): MeshRig = MeshRig(
        listOf(
            MeshBone("low", floatArrayOf(0f, -0.5f, 0f), floatArrayOf(0f, 0f, 0f)),
            MeshBone("high", floatArrayOf(0f, 0f, 0f), floatArrayOf(0f, 0.5f, 0f), 0)
        )
    )

    private fun glbText(bytes: ByteArray): String = String(bytes, Charsets.ISO_8859_1)

    @Test fun unwrapGivesEveryCornerAPlaceInsideThePicture() {
        val m = box()
        val t = MeshTex.unwrap(m, 128)
        assertEquals(m.faces.size, t.uv.size)
        for ((i, f) in t.uv.withIndex()) {
            assertEquals(m.faces[i].ids.size * 2, f.size)
            for (x in f) assertTrue("uv $x is outside the picture", x >= 0f && x <= 1f)
        }
        assertTrue(t.fits(m))
    }

    @Test fun unwrapPaintsTheColoursTheFacesHave() {
        val m = box()
        val t = MeshTex.unwrap(m, 128)
        for (i in m.faces.indices) {
            val f = t.uv[i]
            var u = 0f
            var v = 0f
            for (k in 0 until f.size / 2) { u += f[k * 2]; v += f[k * 2 + 1] }
            u /= (f.size / 2)
            v /= (f.size / 2)
            val px = t.pixels[(v * t.size).toInt() * t.size + (u * t.size).toInt()]
            assertEquals((0xFF shl 24) or blue, px)
        }
    }

    @Test fun aChangeThatAddsFacesMakesTheLayoutNotFit() {
        val m = box()
        val t = MeshTex.unwrap(m, 128)
        val more = EditMesh(m.pos, m.faces + m.faces[0], m.parts)
        assertFalse(t.fits(more))
    }

    @Test fun movingPointsKeepsTheLayout() {
        val m = box()
        val t = MeshTex.unwrap(m, 128)
        val moved = EditMesh(FloatArray(m.pos.size) { m.pos[it] * 2f }, m.faces, m.parts)
        assertTrue(t.fits(moved))
    }

    @Test fun aDabAndAFillChangeThePixels() {
        val t = MeshTex.unwrap(box(), 128)
        val px = t.pixels.copyOf()
        MeshTex.dab(px, t.size, 64f, 64f, 4f, 0xFF0000)
        assertEquals((0xFF shl 24) or 0xFF0000, px[64 * t.size + 64])
        val filled = MeshTex.fill(t, listOf(0), 0x00FF00)
        assertTrue(filled.pixels.indices.any { filled.pixels[it] != t.pixels[it] })
        assertEquals(t.rev + 1, filled.rev)
    }

    @Test fun aPngWrittenCanBeReadBackExactly() {
        val t = MeshTex.unwrap(box(), 128)
        val back = MeshTex.decodePng(t.png())
        assertNotNull(back)
        assertEquals(t.size, back!!.w)
        assertEquals(t.size, back.h)
        assertArrayEquals(t.pixels, back.pixels)
    }

    @Test fun theLayoutSurvivesTheMeshFile() {
        val t = MeshTex.unwrap(box(), 128)
        val text = MeshJson.write(box(), "b", emptyList(), MeshExtras(t, null))
        assertTrue(text.contains("\"uv\""))
        val back = MeshExtras.read(text, t.png())
        val t2 = back.tex
        assertNotNull(t2)
        assertEquals(t.sig, t2!!.sig)
        assertEquals(t.size, t2.size)
        assertEquals(t.uv.size, t2.uv.size)
        assertArrayEquals(t.pixels, t2.pixels)
        // the mesh file is still a mesh file
        assertEquals(box().faces.size, MeshJson.read(text).faces.size)
    }

    @Test fun aMeshWithNeitherPictureNorBonesGivesNoExtras() {
        assertTrue(MeshExtras.read(MeshJson.write(box(), "b"), null).none)
        assertFalse(MeshJson.write(box(), "b").contains("\"uv\""))
    }

    @Test fun theGlbShowsThePaintedPictureOnlyWhenTheLayoutFits() {
        val m = box()
        val t = MeshTex.unwrap(m, 128)
        val withPicture = glbText(MeshGlb.write(m, "b", MeshExtras(t, null)))
        assertTrue(withPicture.contains("TEXCOORD_0"))
        assertTrue(withPicture.contains("baseColorTexture"))
        assertFalse(glbText(MeshGlb.write(m, "b")).contains("TEXCOORD_0"))
        val more = EditMesh(m.pos, m.faces + m.faces[0], m.parts)
        assertFalse(glbText(MeshGlb.write(more, "b", MeshExtras(t, null))).contains("TEXCOORD_0"))
    }

    @Test fun everyPointGetsWeightsThatAddUpToOne() {
        val m = box()
        val wt = rig().weights(m)
        assertEquals(m.vertexCount * 4, wt.w.size)
        for (v in 0 until m.vertexCount) {
            var sum = 0f
            for (k in 0 until 4) sum += wt.w[v * 4 + k]
            assertEquals(1f, sum, 1e-4f)
        }
    }

    @Test fun aPointFollowsTheBoneNearestToIt() {
        val m = box()
        val wt = MeshRig(rig().bones, 0f).weights(m)
        for (v in 0 until m.vertexCount) {
            val y = m.pos[v * 3 + 1]
            val first = wt.joints[v * 4]
            assertEquals(1f, wt.w[v * 4], 1e-4f)
            assertEquals(if (y < 0f) 0 else 1, first)
        }
    }

    @Test fun aBoundPartFollowsOneBoneAlone() {
        val m = box()
        val bound = rig().pin(m.parts[0].name, "high")
        val wt = bound.weights(m)
        for (v in 0 until m.vertexCount) {
            assertEquals(1, wt.joints[v * 4])
            assertEquals(1f, wt.w[v * 4], 1e-4f)
        }
    }

    @Test fun theRestPoseMovesNothingAndATurnedBoneTurnsItsMatrix() {
        val r = rig()
        val rest = r.skinMatrices(null, 0f)
        for (b in rest.indices) {
            assertEquals(1f, rest[b][0], 1e-5f)
            assertEquals(1f, rest[b][5], 1e-5f)
            assertEquals(0f, rest[b][3], 1e-5f)
            assertEquals(0f, rest[b][7], 1e-5f)
        }
        val clip = MeshAnim.setKey(MeshClip("c", 1f, true, emptyList()), MeshRig.TRACK + "high", 0f, floatArrayOf(0f, 0f, 0f, 0f, 90f, 0f, 1f, 1f, 1f))
        val turned = r.skinMatrices(clip, 0f)
        assertEquals(0f, turned[1][0], 1e-4f)
        assertEquals(1f, turned[0][0], 1e-5f)
    }

    @Test fun theRigSurvivesTheMeshFile() {
        val text = MeshJson.write(box(), "b", emptyList(), MeshExtras(null, rig().pin("body", "high")))
        assertTrue(text.contains("\"rig\""))
        val back = MeshExtras.read(text, null).rig
        assertNotNull(back)
        assertEquals(2, back!!.bones.size)
        assertEquals("high", back.bones[1].name)
        assertEquals(0, back.bones[1].parent)
        assertEquals("high", back.pins["body"])
    }

    @Test fun badRigFilesAreRefusedWithAMessage() {
        val loop = "{\"bones\":[{\"name\":\"a\",\"head\":[0,0,0],\"parent\":1},{\"name\":\"b\",\"head\":[0,1,0],\"parent\":0}]}"
        try {
            MeshRig.fromJson(MiniJson.parse(loop))
            org.junit.Assert.fail("a rig whose bones sit on each other should be refused")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("sits on itself"))
        }
    }

    @Test fun bonesMakeTheGlbASkinWithJointsWeightsAndBindMatrices() {
        val text = glbText(MeshGlb.write(box(), "b", emptyList(), MeshExtras(null, rig())))
        assertTrue(text.contains("JOINTS_0"))
        assertTrue(text.contains("WEIGHTS_0"))
        assertTrue(text.contains("inverseBindMatrices"))
        assertTrue(text.contains("\"low\""))
        assertTrue(text.contains("\"high\""))
    }

    @Test fun theKeysOfABonePlayInTheGlb() {
        val clip = MeshAnim.setKey(MeshClip("walk", 1f, true, emptyList()), MeshRig.TRACK + "high", 0.5f, floatArrayOf(0f, 0f, 0f, 0f, 45f, 0f, 1f, 1f, 1f))
        val text = glbText(MeshGlb.write(box(), "b", listOf(clip), MeshExtras(null, rig())))
        assertTrue(text.contains("\"animations\""))
        assertTrue(text.contains("\"walk\""))
    }

    @Test fun meshEditUnwrapsPaintsAndMakesBonesAndKeysThem() {
        val ops = JSONArray(
            "[{\"op\":\"add\",\"shape\":\"box\",\"color\":\"#336699\"}," +
                "{\"op\":\"unwrap\",\"size\":128}," +
                "{\"op\":\"tex_dab\",\"color\":\"#ff0000\",\"at\":[0.5,0.5],\"radius\":4}," +
                "{\"op\":\"bone\",\"name\":\"root\",\"head\":[0,-0.5,0],\"tail\":[0,0,0]}," +
                "{\"op\":\"bone\",\"name\":\"top\",\"head\":[0,0,0],\"tail\":[0,0.5,0],\"parent\":\"root\"}," +
                "{\"op\":\"clip\",\"name\":\"c\",\"duration\":1}," +
                "{\"op\":\"key\",\"clip\":\"c\",\"bone\":\"top\",\"t\":0.5,\"rot\":[0,45,0]}]"
        )
        val r = McpMeshes.applyOps(MeshState.EMPTY, ops)
        assertNotNull(r.extras.tex)
        assertEquals(2, r.extras.activeRig!!.bones.size)
        assertEquals(0, r.extras.activeRig!!.bones[1].parent)
        assertNotNull(r.clips[0].trackOf(MeshRig.TRACK + "top"))
        val px = r.extras.tex!!.pixels
        assertTrue(px.any { it == (0xFF shl 24) or 0xFF0000 })
    }

    @Test fun aPaintStepWithoutAnUnwrapSaysWhatToDo() {
        val ops = JSONArray("[{\"op\":\"add\",\"shape\":\"box\"},{\"op\":\"tex_dab\",\"color\":\"#ff0000\",\"at\":[0.5,0.5]}]")
        try {
            McpMeshes.applyOps(MeshState.EMPTY, ops)
            org.junit.Assert.fail("tex_dab needs a picture")
        } catch (e: McpError) {
            assertTrue(e.hint.contains("unwrap"))
        }
        assertNull(MeshExtras.NONE.tex)
    }
}
