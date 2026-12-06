package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 12.1.0 beta 23: the report line that says which view a GL layer runs on. Nothing here needs a phone. */
class GlViewKindTest {
    @Test
    fun lineSaysWhichViewTheLayerRunsOn() {
        GlViewKind.name = null
        assertNull(GlViewKind.line())
        GlViewKind.name = "TextureView"
        assertEquals("GL layer view: TextureView", GlViewKind.line())
        GlViewKind.name = "SurfaceView"
        assertEquals("GL layer view: SurfaceView (a layer of its own, no TextureView copy)", GlViewKind.line())
        GlViewKind.name = null
    }
}
