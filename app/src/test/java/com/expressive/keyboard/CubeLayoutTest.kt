package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.2.0 beta 75: which pictures are cube maps, and where each face sits in them (GlCubeMap.kt). */
class CubeLayoutTest {
    @Test fun aStripIsSixSquares() {
        assertEquals(CubeLayout.Kind.STRIP, CubeLayout.kind(3072, 512))
        assertEquals(512, CubeLayout.faceSize(3072, 512))
    }

    @Test fun aCrossIsFourByThree() {
        assertEquals(CubeLayout.Kind.CROSS, CubeLayout.kind(2048, 1536))
        assertEquals(512, CubeLayout.faceSize(2048, 1536))
    }

    @Test fun otherShapesAreNotCubeMaps() {
        assertEquals(CubeLayout.Kind.NONE, CubeLayout.kind(2048, 1024))   // the 2 : 1 sky picture
        assertEquals(CubeLayout.Kind.NONE, CubeLayout.kind(1024, 1024))
        assertEquals(CubeLayout.Kind.NONE, CubeLayout.kind(0, 0))
        assertEquals(CubeLayout.Kind.NONE, CubeLayout.kind(1000, 600))
        assertEquals(0, CubeLayout.faceSize(2048, 1024))
    }

    @Test fun everyFaceHasItsOwnCell() {
        for (kind in listOf(CubeLayout.Kind.STRIP, CubeLayout.Kind.CROSS)) {
            val cells = (0 until CubeLayout.FACES).map { CubeLayout.cell(kind, it) }
            assertEquals(kind.name, CubeLayout.FACES, cells.toSet().size)
        }
    }

    @Test fun theCellsStayInsideThePicture() {
        for (f in 0 until CubeLayout.FACES) {
            val (sx, sy) = CubeLayout.cell(CubeLayout.Kind.STRIP, f)
            assertTrue(sx in 0..5 && sy == 0)
            val (cx, cy) = CubeLayout.cell(CubeLayout.Kind.CROSS, f)
            assertTrue(cx in 0..3 && cy in 0..2)
        }
    }

    @Test fun theCrossIsTheUsualHorizontalOne() {
        // faces are numbered +X, -X, +Y, -Y, +Z, -Z
        assertEquals(2 to 1, CubeLayout.cell(CubeLayout.Kind.CROSS, 0))
        assertEquals(0 to 1, CubeLayout.cell(CubeLayout.Kind.CROSS, 1))
        assertEquals(1 to 0, CubeLayout.cell(CubeLayout.Kind.CROSS, 2))
        assertEquals(1 to 2, CubeLayout.cell(CubeLayout.Kind.CROSS, 3))
        assertEquals(1 to 1, CubeLayout.cell(CubeLayout.Kind.CROSS, 4))
        assertEquals(3 to 1, CubeLayout.cell(CubeLayout.Kind.CROSS, 5))
    }
}
