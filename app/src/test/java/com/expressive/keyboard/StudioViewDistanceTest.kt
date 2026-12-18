package com.expressive.keyboard

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class StudioViewDistanceTest {
    @After
    fun let_go() {
        GlTier.studioOpen = false
        GlTier.studioDistance = -1f
    }

    @Test
    fun theToolbarDistanceCountsOnlyWhileAStudioIsOpenAndOnlyWhenPicked() {
        GlTier.studioOpen = false
        GlTier.studioDistance = -1f
        val byTier = GlTier.distanceFor(80f)
        GlTier.studioDistance = 500f
        assertEquals(byTier, GlTier.distanceFor(80f), 0f)
        GlTier.studioOpen = true
        assertEquals(500f, GlTier.distanceFor(80f), 0f)
        assertEquals(500f, GlTier.distanceFor(0f), 0f)
        GlTier.studioDistance = 0f
        assertEquals(0f, GlTier.distanceFor(80f), 0f)
        GlTier.studioDistance = -1f
        assertEquals(byTier, GlTier.distanceFor(80f), 0f)
    }
}
