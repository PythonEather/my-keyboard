package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** 12.2.0 beta 38, PocketLight Model editor: modifiers (MeshMods), camo in the .glb, knife, bridge and merge (MeshCut). Started by hand from the Actions tab (Test mesh editor). */
class MeshModsTest {
    private val grey = 0x808080

    private fun box(): EditMesh = MeshPrims.build("box", grey)

    private fun with(mod: MeshMod): MeshState = MeshMods.add(MeshState(box(), emptySet()), 0, mod)

    @Test fun mirrorMakesTheMirrorImageAndTakesTheModifierOffTheResult() {
        val st = with(MeshMod("mirror", axis = 0, at = 3f))
        val baked = MeshMods.bake(st.mesh)
        assertEquals(12, baked.faces.size)
        assertEquals(16, baked.vertexCount)
        assertTrue(baked.parts[0].mods.none { it.isGeometry })
        assertEquals(1, st.mesh.parts[0].mods.size)
    }

    @Test fun arrayMakesCountCopiesInAll() {
        val baked = MeshMods.bake(with(MeshMod("array", count = 3, offset = floatArrayOf(2f, 0f, 0f))).mesh)
        assertEquals(18, baked.faces.size)
    }

    @Test fun subdivideCutsEveryFaceInFour() {
        assertEquals(24, MeshMods.bake(with(MeshMod("subdivide", levels = 1)).mesh).faces.size)
        assertEquals(96, MeshMods.bake(with(MeshMod("subdivide", levels = 2)).mesh).faces.size)
        assertEquals(24, MeshMods.bake(with(MeshMod("subdivide", levels = 1, smooth = true)).mesh).faces.size)
    }

    @Test fun solidifyHollowsAClosedShape() {
        assertEquals(12, MeshMods.bake(with(MeshMod("solidify", thickness = 0.1f)).mesh).faces.size)
    }

    @Test fun aCamoModifierAloneChangesNoFace() {
        val m = with(MeshMod("camo")).mesh
        assertSame(m, MeshMods.bake(m))
    }

    @Test fun aNewCamoTakesThePlaceOfTheOldOne() {
        val st = MeshMods.add(with(MeshMod("camo", seed = 1)), 0, MeshMod("camo", seed = 2))
        assertEquals(1, st.mesh.parts[0].mods.size)
        assertEquals(2, st.mesh.parts[0].mods[0].seed)
    }

    @Test fun applyMakesTheFacesRealAndKeepsNoGeometryModifier() {
        val st = MeshMods.apply(with(MeshMod("mirror", axis = 1, at = 5f)), null)
        assertEquals(12, st.mesh.faces.size)
        assertTrue(st.mesh.parts[0].mods.isEmpty())
        assertTrue(st.sel.isEmpty())
    }

    @Test fun aBadModifierIsRefused() {
        try {
            MeshMods.add(MeshState(box(), emptySet()), 0, MeshMod("array", count = 1))
            fail("count 1 should be refused")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("array"))
        }
    }

    @Test fun theModifiersSurviveTheMeshFile() {
        var st = with(MeshMod("mirror", axis = 2, at = 0.5f))
        st = MeshMods.add(st, 0, MeshMod("camo", colors = MeshMods.DESERT, size = 2f, seed = 7))
        val back = MeshJson.read(MeshJson.write(st.mesh, "t"))
        val mods = back.parts[0].mods
        assertEquals(listOf("mirror", "camo"), mods.map { it.type })
        assertEquals(2, mods[0].axis)
        assertEquals(0.5f, mods[0].at, 1e-4f)
        assertEquals(MeshMods.DESERT, mods[1].colors)
        assertEquals(7, mods[1].seed)
    }

    @Test fun theGlbOfACamoPartHasUvAndAPicture() {
        val st = with(MeshMod("camo", size = 1f))
        val text = String(MeshGlb.write(st.mesh, "t"), Charsets.ISO_8859_1)
        assertTrue(text.contains("TEXCOORD_0"))
        assertTrue(text.contains("image/png"))
        val plain = String(MeshGlb.write(box(), "t"), Charsets.ISO_8859_1)
        assertTrue(!plain.contains("TEXCOORD_0"))
    }

    @Test fun theKnifeCutsOneFaceInTwo() {
        val m = box()
        val ids = m.faces[4].ids
        val r = MeshCut.knifePoints(m, ids[0], ids[2])
        assertEquals(m.faces.size + 1, r.mesh.faces.size)
        assertEquals(2, r.picked.size)
        assertEquals(m.vertexCount, r.mesh.vertexCount)
    }

    @Test fun theKnifeBetweenTwoEdgesAddsTwoPoints() {
        val m = box()
        val ids = m.faces[4].ids
        val e1 = MeshPoints.edgeKey(ids[0], ids[1])
        val e2 = MeshPoints.edgeKey(ids[2], ids[3])
        val r = MeshCut.knifeEdges(m, e1, e2)
        assertEquals(m.faces.size + 1, r.mesh.faces.size)
        assertEquals(m.vertexCount + 2, r.mesh.vertexCount)
    }

    @Test fun aBridgeJoinsTwoFacesWithARing() {
        val pos = floatArrayOf(
            0f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 1f, 0f, 0f, 1f,
            0f, 1f, 0f, 1f, 1f, 0f, 1f, 1f, 1f, 0f, 1f, 1f
        )
        val m = EditMesh(pos, listOf(MeshFace(intArrayOf(0, 1, 2, 3), grey), MeshFace(intArrayOf(7, 6, 5, 4), grey)))
        val r = MeshCut.bridge(m, 0, 1)
        assertEquals(4, r.mesh.faces.size)
        assertEquals(4, r.picked.size)
        assertEquals(8, r.mesh.vertexCount)
        assertTrue(MeshInfo.flatFaces(r.mesh).isEmpty())
    }

    @Test fun mergeJoinsPointsThatTouch() {
        val pos = floatArrayOf(
            0f, 0f, 0f, 1f, 0f, 0f, 1f, 1f, 0f, 0f, 1f, 0f,
            1f, 0f, 0f, 2f, 0f, 0f, 2f, 1f, 0f, 1f, 1f, 0f
        )
        val m = EditMesh(pos, listOf(MeshFace(intArrayOf(0, 1, 2, 3), grey), MeshFace(intArrayOf(4, 5, 6, 7), grey)))
        val r = MeshCut.mergeNear(m, null, 0.01f)
        assertEquals(6, r.mesh.vertexCount)
        assertEquals(2, r.mesh.faces.size)
        try {
            MeshCut.mergeNear(r.mesh, null, 0.01f)
            fail("nothing is left to merge")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("close"))
        }
    }

    // 12.2.0 beta 42: decimate. A plain JVM has no native library, so a stand-in keeps the first triangles of each group.
    private fun keepShare(pos: FloatArray, points: Int, tris: IntArray, groups: IntArray, groupCount: Int, ratio: Float): IntArray? {
        val out = ArrayList<Int>()
        for (g in 0 until groupCount) {
            val mine = groups.indices.filter { groups[it] == g }
            val keep = Math.round(mine.size * ratio).coerceAtLeast(1)
            for (t in mine.take(keep)) { out.add(tris[t * 3]); out.add(tris[t * 3 + 1]); out.add(tris[t * 3 + 2]); out.add(g) }
        }
        return out.toIntArray()
    }

    private fun twoColourBox(): EditMesh {
        val b = box()
        return EditMesh(b.pos, b.faces.mapIndexed { i, f -> MeshFace(f.ids, if (i < 3) 0xFF0000 else 0x00FF00, f.part) }, b.parts)
    }

    @Test fun decimateKeepsTheColourOfEachGroupAndTheModifierStaysOnThePart() {
        MeshReduce.engine = ::keepShare
        try {
            val st = MeshMods.add(MeshState(twoColourBox(), emptySet()), 0, MeshMod("decimate", ratio = 0.5f))
            val baked = MeshMods.bake(st.mesh)
            // 6 four-sided faces are 12 triangles, 6 in each colour; half of them stay
            assertEquals(6, baked.faces.size)
            assertTrue(baked.faces.all { it.ids.size == 3 })
            assertEquals(3, baked.faces.count { it.color == 0xFF0000 })
            assertEquals(3, baked.faces.count { it.color == 0x00FF00 })
            assertTrue(baked.parts[0].mods.none { it.isGeometry })
            assertEquals(6, st.mesh.faces.size)
            assertEquals(1, st.mesh.parts[0].mods.size)
        } finally { MeshReduce.engine = null }
    }

    @Test fun applyingADecimateMakesTheTrianglesRealAndDropsThePointsNobodyUses() {
        MeshReduce.engine = ::keepShare
        try {
            val st = MeshMods.apply(MeshMods.add(MeshState(twoColourBox(), emptySet()), 0, MeshMod("decimate", ratio = 0.25f)), null)
            assertEquals(4, st.mesh.faces.size)
            assertTrue(st.mesh.parts[0].mods.isEmpty())
            assertTrue(st.mesh.faces.all { f -> f.ids.all { it in 0 until st.mesh.vertexCount } })
        } finally { MeshReduce.engine = null }
    }

    @Test fun aDecimateGoesInTheMeshFileAndComesBack() {
        val json = MeshMods.toJson(listOf(MeshMod("decimate", ratio = 0.25f)))
        val back = MeshMods.fromJson(json, "body")
        assertEquals(1, back.size)
        assertEquals("decimate", back[0].type)
        assertEquals(0.25f, back[0].ratio, 1e-6f)
        assertEquals("decimate 25%", back[0].label())
    }

    @Test fun aDecimateRatioOutsideTheRangeIsRefused() {
        for (bad in listOf(0f, 0.01f, 0.96f, 1f, Float.NaN)) {
            try {
                MeshMods.add(MeshState(box(), emptySet()), 0, MeshMod("decimate", ratio = bad))
                fail("ratio $bad should be refused")
            } catch (e: IllegalArgumentException) { assertTrue(e.message!!.contains("ratio")) }
        }
    }

    @Test fun withoutTheNativeLibraryADecimateSaysSoInsteadOfChangingNothing() {
        MeshReduce.engine = null
        val st = MeshMods.add(MeshState(box(), emptySet()), 0, MeshMod("decimate", ratio = 0.5f))
        try {
            MeshMods.bake(st.mesh)
            fail("a plain JVM has no native library")
        } catch (e: IllegalArgumentException) { assertTrue(e.message!!.contains("native library")) }
    }
}
