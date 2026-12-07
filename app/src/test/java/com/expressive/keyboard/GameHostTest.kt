package com.expressive.keyboard

import android.content.pm.ActivityInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 12.1.0 beta 24: when a full-screen plugin screen may run in the game Activity, the screen direction it asks for, and the report line. Nothing here needs a phone. */
class GameHostTest {
    @Test
    fun onlyAFullScreenScreenWithoutKeysAndWithTheSwitchOnGoesToTheActivity() {
        assertNull(GameHost.whyNot(true, "fullscreen", false, 29))
        assertEquals("switch off", GameHost.whyNot(false, "fullscreen", false, 29))
        assertEquals("the plugin asked for keys under the screen", GameHost.whyNot(true, "fullscreen", true, 29))
        assertEquals("not a full-screen screen", GameHost.whyNot(true, "floating", false, 29))
        assertEquals("Android below 8", GameHost.whyNot(true, "fullscreen", false, 25))
    }

    @Test
    fun theTurnOfTheDisplayPicksTheScreenDirection() {
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, GameHost.orientationFor(90))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE, GameHost.orientationFor(-90))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_LOCKED, GameHost.orientationFor(0))
    }

    @Test
    fun theManifestOrientationAsksForATurnOnlyWhenThePhoneIsHeldTheOtherWay() {
        // "any": nothing is asked
        assertNull(GameHost.orientationFor(90, "any", false))
        assertNull(GameHost.orientationFor(0, "any", true))
        // portrait: a turn from landscape, a lock when it is held portrait already
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, GameHost.orientationFor(0, "portrait", true))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_LOCKED, GameHost.orientationFor(0, "portrait", false))
        // landscape: the other way round, and it wins over the turn of the display
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, GameHost.orientationFor(0, "landscape", false))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_LOCKED, GameHost.orientationFor(90, "landscape", true))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, GameHost.orientationFor(90, "portrait", true))
        // not set: from the display, as before
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, GameHost.orientationFor(90, null, false))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE, GameHost.orientationFor(-90, null, false))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_LOCKED, GameHost.orientationFor(0, null, false))
    }

    @Test
    fun theExpectedCanvasFollowsTheManifestOrientation() {
        assertEquals(listOf(360f, 800f), GameHost.expectedDp(1600, 720, 90, 2f, "portrait").toList())
        assertEquals(listOf(800f, 360f), GameHost.expectedDp(720, 1600, 0, 2f, "landscape").toList())
        assertEquals(listOf(360f, 800f), GameHost.expectedDp(720, 1600, 90, 2f, "any").toList())
        assertEquals(listOf(800f, 360f), GameHost.expectedDp(720, 1600, 90, 2f, null).toList())
    }

    @Test
    fun expectedCanvasIsLandscapeForATurnAndAsHeldOtherwise() {
        // 720 x 1600 px at 2.0 density (360 x 800 dp): a turned screen is 800 x 360 dp, a plain full screen stays 360 x 800
        assertEquals(listOf(800f, 360f), GameHost.expectedDp(720, 1600, 90, 2f).toList())
        assertEquals(listOf(800f, 360f), GameHost.expectedDp(1600, 720, -90, 2f).toList())
        assertEquals(listOf(360f, 800f), GameHost.expectedDp(720, 1600, 0, 2f).toList())
        assertEquals(listOf(720f, 1600f), GameHost.expectedDp(720, 1600, 0, 0f).toList())
    }

    @Test
    fun lineAddsTheCanvasWhenItIsKnown() {
        GameHost.status = "own Activity"
        GameHost.canvas = "800 x 360 dp"
        assertEquals("Game screen: own Activity, canvas 800 x 360 dp", GameHost.line())
        GameHost.canvas = null
        GameHost.status = null
    }

    @Test
    fun lineSaysWhatTheGameScreenRanOn() {
        GameHost.status = null
        assertNull(GameHost.line())
        GameHost.status = "own Activity"
        assertEquals("Game screen: own Activity", GameHost.line())
        GameHost.status = null
    }

    @Test
    fun theScreenDirectionPicksTheActivityClass() {
        assertEquals("plain", GameHost.kindFor(null))
        assertEquals("landscape", GameHost.kindFor(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE))
        assertEquals("reverse landscape", GameHost.kindFor(ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE))
        assertEquals("portrait", GameHost.kindFor(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT))
        assertEquals("locked", GameHost.kindFor(ActivityInfo.SCREEN_ORIENTATION_LOCKED))
        // the pairs the launch uses: a landscape game on a phone held portrait needs the landscape class, a portrait game held portrait only a lock
        assertEquals("landscape", GameHost.kindFor(GameHost.orientationFor(0, "landscape", false)))
        assertEquals("locked", GameHost.kindFor(GameHost.orientationFor(0, "portrait", false)))
        assertEquals("plain", GameHost.kindFor(GameHost.orientationFor(0, "any", false)))
    }
}
