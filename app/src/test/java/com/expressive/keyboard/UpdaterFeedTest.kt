package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/** The public release feed is the fallback when the GitHub API refuses the update check (12.0.0 beta 6). */
class UpdaterFeedTest {
    private val repo = "PythonEather/my-keyboard"
    private val feed = """<feed>
<entry><id>1</id><link rel="alternate" type="text/html" href="https://github.com/PythonEather/my-keyboard/releases/tag/v12.0.0beta6"/><title>12.0.0beta6</title></entry>
<entry><id>2</id><link rel="alternate" type="text/html" href="https://github.com/PythonEather/my-keyboard/releases/tag/v12.0.0beta5"/><title>12.0.0beta5</title></entry>
<entry><id>3</id><link rel="alternate" type="text/html" href="https://github.com/PythonEather/my-keyboard/releases/tag/v11.2.45"/><title>11.2.45</title></entry>
</feed>"""

    @Test
    fun readsTagsAndBuildsApkLinks() {
        val rows = UpdateLogic.rowsFromFeed(feed, repo)
        assertEquals(3, rows.size)
        assertEquals("v12.0.0beta6", rows[0].tag)
        assertEquals(
            "https://github.com/PythonEather/my-keyboard/releases/download/v12.0.0beta6/ExpressiveKeyboard-12.0.0beta6.apk",
            rows[0].assets[0].url
        )
    }

    @Test
    fun betaUsersGetTheNewestBeta() {
        val info = UpdateLogic.pick(UpdateLogic.rowsFromFeed(feed, repo), true)
        assertNotNull(info)
        assertEquals("12.0.0", info!!.version)
        assertEquals(6, info.betaNo)
        assertEquals(true, UpdateLogic.newerRelease(info.version, info.beta, "12.0.0beta5", info.betaNo))
    }

    @Test
    fun otherUsersGetStableOnly() {
        val info = UpdateLogic.pick(UpdateLogic.rowsFromFeed(feed, repo), false)
        assertNotNull(info)
        assertEquals("11.2.45", info!!.version)
        assertEquals(false, info.beta)
    }
}
