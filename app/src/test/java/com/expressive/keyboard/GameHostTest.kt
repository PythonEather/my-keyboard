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

    @Test
    fun aLandscapeGameOnAnUprightPhoneIsTurnedByTheAppOnlyWhenTheSwitchIsOn() {
        val land = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        val rev = ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
        assertEquals(90, GameHost.pictureTurnFor(land, false, true))
        assertEquals(-90, GameHost.pictureTurnFor(rev, false, true))
        // the switch is off: Android turns the screen, the app turns nothing
        assertEquals(0, GameHost.pictureTurnFor(land, false, false))
        // the phone is already held sideways: nothing to turn
        assertEquals(0, GameHost.pictureTurnFor(land, true, true))
        // a game that follows the phone, or wants an upright screen, is never turned
        assertEquals(0, GameHost.pictureTurnFor(null, false, true))
        assertEquals(0, GameHost.pictureTurnFor(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, false, true))
        assertEquals(0, GameHost.pictureTurnFor(ActivityInfo.SCREEN_ORIENTATION_LOCKED, false, true))
    }

    @Test
    fun theLaunchPairsGiveTheRightPictureTurn() {
        assertEquals(90, GameHost.pictureTurnFor(GameHost.orientationFor(0, "landscape", false), false, true))
        assertEquals(90, GameHost.pictureTurnFor(GameHost.orientationFor(90, null, false), false, true))
        assertEquals(-90, GameHost.pictureTurnFor(GameHost.orientationFor(-90, null, false), false, true))
        assertEquals(0, GameHost.pictureTurnFor(GameHost.orientationFor(0, "any", false), false, true))
        assertEquals(0, GameHost.pictureTurnFor(GameHost.orientationFor(0, "portrait", false), false, true))
    }

    @Test
    fun aStepOutsideAClosingGameIsNotTraced() {
        // no close is being traced: the step just runs and its value comes back, and a mark does nothing
        assertEquals(7, CloseTrace.timed("a step") { 7 })
        CloseTrace.mark("nothing running")
    }

    @Test
    fun theLineAddsTheCloseStallsOnTheirOwnLines() {
        GameHost.status = "own Activity"
        GameHost.closeTimes = "from the plugin closing its screen: finish() took 13 ms (ends +14 ms)"
        GameHost.closeStalls = "  Close stall: main thread stood in one place about 220 ms from +40 ms: a < b"
        assertEquals(
            "Game screen: own Activity, close: from the plugin closing its screen: finish() took 13 ms (ends +14 ms)\n" +
                "  Close stall: main thread stood in one place about 220 ms from +40 ms: a < b",
            GameHost.line()
        )
        GameHost.closeStalls = null
        GameHost.closeTimes = null
        GameHost.status = null
    }

    private fun glItem(w: Float = 0f, h: Float = 0f, alpha: Float = 1f, rotation: Float = 0f, feedback: Boolean = false) = OverlayItem.Gl(
        0f, 0f, w, h, "", "", emptyMap(), null, 1f, 0, false, androidx.compose.ui.graphics.Color.Black, alpha, rotation, feedback = feedback
    )

    @Test
    fun theGlTurnNeedsThePictureTurnTheSwitchAndSmoothScaling() {
        assertEquals(90, GameHost.glTurnFor(90, true, true))
        assertEquals(-90, GameHost.glTurnFor(-90, true, true))
        assertEquals(0, GameHost.glTurnFor(0, true, true))
        assertEquals(0, GameHost.glTurnFor(90, false, true))
        assertEquals(0, GameHost.glTurnFor(90, true, false))
    }

    @Test
    fun onlyALayerThatFillsTheScreenGoesToTheTurnedHost() {
        assertEquals(true, GlTurn.fits(glItem()))
        assertEquals(false, GlTurn.fits(glItem(w = 100f, h = 50f)))
        assertEquals(false, GlTurn.fits(glItem(alpha = 0.5f)))
        assertEquals(false, GlTurn.fits(glItem(rotation = 10f)))
        assertEquals(false, GlTurn.fits(glItem(feedback = true)))
    }
}
